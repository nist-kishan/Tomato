package com.tomato.payment;

import com.tomato.auth.JwtService;
import com.tomato.auth.SecurityConfig;
import com.tomato.common.GlobalExceptionHandler;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.OrderWriter;
import com.tomato.order.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PaymentWebhookController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        PaymentWebhookService.class,
        HmacWebhookSignatureVerifier.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600",
        "tomato.payment.webhook-secret=test-webhook-secret"
})
class PaymentWebhookControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HmacWebhookSignatureVerifier verifier;

    @MockitoBean
    private PaymentEventStore paymentEventStore;

    @MockitoBean
    private OrderReader orderReader;

    @MockitoBean
    private OrderWriter orderWriter;

    private String sign(String ts, byte[] body) {
        return HexFormat.of().formatHex(verifier.computeHmac(ts, body));
    }

    private OrderRecord placedOrder(UUID orderId, long total) {
        return new OrderRecord(
                orderId, UUID.randomUUID(), UUID.randomUUID(), null,
                OrderStatus.PLACED, PaymentStatus.PENDING, total, 12.9, 77.6,
                0, Instant.now(), Instant.now()
        );
    }

    @Test
    void validWebhookMarksOrderPaid() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = ("{\"event_id\":\"evt_1\",\"order_id\":\"" + orderId + "\",\"amount\":25000}")
                .getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert("evt_1", orderId, 25000L)).thenReturn(true);
        when(orderWriter.markPaid(orderId)).thenReturn(1);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tomato-Timestamp", ts)
                        .header("X-Tomato-Signature", sign(ts, body))
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.eventId").value("evt_1"));

        verify(orderWriter).markPaid(orderId);
    }

    @Test
    void replayedEventIdReturns409() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = ("{\"event_id\":\"evt_dup\",\"order_id\":\"" + orderId + "\",\"amount\":25000}")
                .getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert("evt_dup", orderId, 25000L)).thenReturn(false);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tomato-Timestamp", ts)
                        .header("X-Tomato-Signature", sign(ts, body))
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_PAYMENT_EVENT"));
    }

    @Test
    void badSignatureReturns401() throws Exception {
        byte[] body = "{\"event_id\":\"evt_2\"}".getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tomato-Timestamp", ts)
                        .header("X-Tomato-Signature", "deadbeef")
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_SIGNATURE"));
    }

    @Test
    void amountMismatchReturns400() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = ("{\"event_id\":\"evt_bad_amt\",\"order_id\":\"" + orderId + "\",\"amount\":100}")
                .getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert("evt_bad_amt", orderId, 100L)).thenReturn(true);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tomato-Timestamp", ts)
                        .header("X-Tomato-Signature", sign(ts, body))
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("AMOUNT_MISMATCH"));
    }

    @Test
    void cancelledOrderWebhookReturns409() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = ("{\"event_id\":\"evt_cancel\",\"order_id\":\"" + orderId + "\",\"amount\":25000}")
                .getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());
        OrderRecord cancelled = new OrderRecord(
                orderId, UUID.randomUUID(), UUID.randomUUID(), null,
                OrderStatus.CANCELLED, PaymentStatus.PENDING, 25000L, 12.9, 77.6,
                1, Instant.now(), Instant.now()
        );

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(cancelled));
        when(paymentEventStore.tryInsert("evt_cancel", orderId, 25000L)).thenReturn(true);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tomato-Timestamp", ts)
                        .header("X-Tomato-Signature", sign(ts, body))
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ORDER_CANCELLED"));
    }

    @Test
    void alreadyPaidOrderWithNewEventIdReturns409() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = ("{\"event_id\":\"evt_second\",\"order_id\":\"" + orderId + "\",\"amount\":25000}")
                .getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());
        OrderRecord paid = new OrderRecord(
                orderId, UUID.randomUUID(), UUID.randomUUID(), null,
                OrderStatus.PLACED, PaymentStatus.PAID, 25000L, 12.9, 77.6,
                1, Instant.now(), Instant.now()
        );

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(paid));
        when(paymentEventStore.tryInsert("evt_second", orderId, 25000L)).thenReturn(true);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tomato-Timestamp", ts)
                        .header("X-Tomato-Signature", sign(ts, body))
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ORDER_ALREADY_PAID"));
    }

    @Test
    void eventIdWithSpecialCharsIsSafelyJsonSerialized() throws Exception {
        UUID orderId = UUID.randomUUID();
        String nastyEventId = "evt_1\",\"injected\":true,\"x\":\"y";
        byte[] body = ("{\"event_id\":\"evt_1\\\",\\\"injected\\\":true,\\\"x\\\":\\\"y\",\"order_id\":\"" + orderId + "\",\"amount\":25000}")
                .getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert(nastyEventId, orderId, 25000L)).thenReturn(true);
        when(orderWriter.markPaid(orderId)).thenReturn(1);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tomato-Timestamp", ts)
                        .header("X-Tomato-Signature", sign(ts, body))
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    void briefContractXSignatureAndNestedBodyMarksOrderPaid() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = ("{\"id\":\"evt_brief_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":25000}}")
                .getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String xSig = "t=" + ts + ",v1=" + sign(ts, body);

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert("evt_brief_1", orderId, 25000L)).thenReturn(true);
        when(orderWriter.markPaid(orderId)).thenReturn(1);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Signature", xSig)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.eventId").value("evt_brief_1"));

        verify(orderWriter).markPaid(orderId);
    }

    @Test
    void briefContractMalformedXSignatureReturns401() throws Exception {
        byte[] body = "{\"id\":\"evt_bad\",\"type\":\"payment.succeeded\",\"data\":{}}".getBytes(StandardCharsets.UTF_8);

        mvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Signature", "invalid-format")
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_SIGNATURE"));
    }
}
