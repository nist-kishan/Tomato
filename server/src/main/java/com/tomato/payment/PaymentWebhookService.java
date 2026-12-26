package com.tomato.payment;

import com.tomato.common.ApiException;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.OrderWriter;
import com.tomato.order.PaymentStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

@Service
public class PaymentWebhookService {

    private final WebhookSignatureVerifier signatureVerifier;
    private final PaymentEventStore paymentEventStore;
    private final OrderReader orderReader;
    private final OrderWriter orderWriter;
    private final ObjectMapper objectMapper;

    public PaymentWebhookService(
            WebhookSignatureVerifier signatureVerifier,
            PaymentEventStore paymentEventStore,
            OrderReader orderReader,
            OrderWriter orderWriter,
            ObjectMapper objectMapper) {
        this.signatureVerifier = signatureVerifier;
        this.paymentEventStore = paymentEventStore;
        this.orderReader = orderReader;
        this.orderWriter = orderWriter;
        this.objectMapper = objectMapper;
    }

    public record WebhookResult(String eventId, UUID orderId, String status) {
    }

    @Transactional
    public WebhookResult handleWebhook(String timestampHeader, String signatureHeader, byte[] rawBody) {
        signatureVerifier.verify(timestampHeader, signatureHeader, rawBody);

        JsonNode root = parseJson(rawBody);

        // Brief contract: {"id": "...", "type": "payment.succeeded", "data": {"order_id": "...", "amount": ...}}
        if (root.has("type") && !"payment.succeeded".equals(root.path("type").asString(""))) {
            return new WebhookResult(root.path("id").asString(null), null, "IGNORED");
        }

        String eventId;
        String orderIdRaw;
        long amount;

        if (root.has("data") && root.path("data").isObject()) {
            JsonNode data = root.path("data");
            eventId = root.path("id").asString("");
            orderIdRaw = data.path("order_id").asString("");
            amount = data.path("amount").asLong(-1);
        } else {
            // Backwards compatibility for flat {"event_id", "order_id", "amount"}
            eventId = root.path("event_id").asString("");
            orderIdRaw = root.path("order_id").asString("");
            amount = root.path("amount").asLong(-1);
        }

        if (eventId.isBlank() || orderIdRaw.isBlank()) {
            throw ApiException.badRequest("INVALID_WEBHOOK_PAYLOAD", "event id and order_id are required");
        }
        UUID orderId = parseUuid(orderIdRaw);
        if (amount < 0) {
            throw ApiException.badRequest("INVALID_AMOUNT", "amount must be non-negative");
        }

        OrderRecord order = orderReader.findByIdForUpdate(orderId)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));

        boolean inserted = paymentEventStore.tryInsert(eventId, order.id(), amount);
        if (!inserted) {
            throw ApiException.conflict("DUPLICATE_PAYMENT_EVENT", "Payment event has already been processed");
        }

        if (order.status() == OrderStatus.CANCELLED) {
            throw ApiException.conflict("ORDER_CANCELLED", "Cannot mark a cancelled order as PAID");
        }

        if (order.paymentStatus() == PaymentStatus.PAID) {
            throw ApiException.conflict("ORDER_ALREADY_PAID", "Order has already been paid");
        }

        if (amount != order.total()) {
            throw ApiException.badRequest(
                    "AMOUNT_MISMATCH",
                    "Payment amount does not match order total"
            );
        }

        int updated = orderWriter.markPaid(order.id());
        if (updated == 0) {
            throw ApiException.conflict("ORDER_ALREADY_PAID", "Order payment status could not be updated");
        }

        String detailJson = objectMapper.writeValueAsString(Map.of(
                "eventId", eventId,
                "amount", amount
        ));
        orderWriter.insertEvent(order.id(), "PAYMENT_RECEIVED", detailJson);

        return new WebhookResult(eventId, order.id(), "PAID");
    }

    private JsonNode parseJson(byte[] rawBody) {
        try {
            return objectMapper.readTree(rawBody);
        } catch (JacksonException ex) {
            throw ApiException.badRequest("MALFORMED_JSON", "Webhook body could not be parsed");
        }
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("INVALID_ORDER_ID", "order_id must be a valid UUID");
        }
    }
}
