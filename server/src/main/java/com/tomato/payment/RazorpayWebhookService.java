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
import java.util.Set;
import java.util.UUID;

@Service
public class RazorpayWebhookService {

    private static final Set<String> HANDLED_EVENTS = Set.of("payment.captured", "order.paid");

    private final RazorpayWebhookSignatureVerifier verifier;
    private final PaymentEventStore paymentEventStore;
    private final OrderReader orderReader;
    private final OrderWriter orderWriter;
    private final ObjectMapper objectMapper;

    public RazorpayWebhookService(
            RazorpayWebhookSignatureVerifier verifier,
            PaymentEventStore paymentEventStore,
            OrderReader orderReader,
            OrderWriter orderWriter,
            ObjectMapper objectMapper) {
        this.verifier = verifier;
        this.paymentEventStore = paymentEventStore;
        this.orderReader = orderReader;
        this.orderWriter = orderWriter;
        this.objectMapper = objectMapper;
    }

    public record RazorpayResult(String eventId, UUID orderId, String status) {
    }

    @Transactional
    public RazorpayResult handleWebhook(String signatureHeader, String eventIdHeader, byte[] rawBody) {
        verifier.verify(signatureHeader, rawBody);

        JsonNode root = parseJson(rawBody);
        String eventType = root.path("event").asString("");
        if (!HANDLED_EVENTS.contains(eventType)) {
            return new RazorpayResult(eventIdHeader, null, "IGNORED");
        }

        JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
        String eventId = (eventIdHeader != null && !eventIdHeader.isBlank())
                ? eventIdHeader.trim()
                : paymentEntity.path("id").asString("");
        if (eventId.isBlank()) {
            throw ApiException.badRequest("INVALID_WEBHOOK_PAYLOAD", "Missing Razorpay event or payment id");
        }

        String orderIdRaw = paymentEntity.path("notes").path("order_id").asString("");
        UUID orderId = parseUuid(orderIdRaw);
        long amountPaise = paymentEntity.path("amount").asLong(-1);
        if (amountPaise < 0) {
            throw ApiException.badRequest("INVALID_AMOUNT", "Razorpay payment amount must be non-negative");
        }

        OrderRecord order = orderReader.findByIdForUpdate(orderId)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));

        boolean inserted = paymentEventStore.tryInsert(eventId, order.id(), amountPaise);
        if (!inserted) {
            throw ApiException.conflict("DUPLICATE_PAYMENT_EVENT", "Payment event has already been processed");
        }

        if (order.status() == OrderStatus.CANCELLED) {
            throw ApiException.conflict("ORDER_CANCELLED", "Cannot mark a cancelled order as PAID");
        }
        if (order.paymentStatus() == PaymentStatus.PAID) {
            throw ApiException.conflict("ORDER_ALREADY_PAID", "Order has already been paid");
        }
        if (amountPaise != order.total()) {
            throw ApiException.badRequest("AMOUNT_MISMATCH", "Payment amount does not match order total");
        }

        int updated = orderWriter.markPaid(order.id());
        if (updated == 0) {
            throw ApiException.conflict("ORDER_ALREADY_PAID", "Order payment status could not be updated");
        }

        String detailJson = objectMapper.writeValueAsString(Map.of(
                "provider", "razorpay",
                "eventId", eventId,
                "event", eventType,
                "amount", amountPaise
        ));
        orderWriter.insertEvent(order.id(), "PAYMENT_RECEIVED", detailJson);

        return new RazorpayResult(eventId, order.id(), "PAID");
    }

    private JsonNode parseJson(byte[] rawBody) {
        try {
            return objectMapper.readTree(rawBody);
        } catch (JacksonException ex) {
            throw ApiException.badRequest("MALFORMED_JSON", "Razorpay webhook body could not be parsed");
        }
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("INVALID_ORDER_ID", "payload.payment.entity.notes.order_id must be a valid UUID");
        }
    }
}
