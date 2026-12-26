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

@WebMvcTest(controllers = RazorpayWebhookController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        RazorpayWebhookService.class,
        RazorpayWebhookSignatureVerifier.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600",
        "tomato.payment.razorpay-webhook-secret=rzp_test_webhook_secret"
})
class RazorpayWebhookControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RazorpayWebhookSignatureVerifier verifier;

    @MockitoBean
    private PaymentEventStore paymentEventStore;

    @MockitoBean
    private OrderReader orderReader;

    @MockitoBean
    private OrderWriter orderWriter;

    private String sign(byte[] body) {
        return HexFormat.of().formatHex(verifier.computeHmac(body));
    }

    private String capturedJson(UUID orderId, long amountPaise) {
        return """
                {
                  "event": "payment.captured",
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_Rzp123",
                        "amount": %d,
                        "notes": { "order_id": "%s" }
                      }
                    }
                  }
                }
                """.formatted(amountPaise, orderId);
    }

    private OrderRecord placedOrder(UUID orderId, long total) {
        return new OrderRecord(
                orderId, UUID.randomUUID(), UUID.randomUUID(), null,
                OrderStatus.PLACED, PaymentStatus.PENDING, total, 12.97, 77.59,
                0, Instant.now(), Instant.now()
        );
    }

    @Test
    void validRazorpayCapturedWebhookMarksOrderPaid() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = capturedJson(orderId, 25000L).getBytes(StandardCharsets.UTF_8);

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert("rzp_evt_1", orderId, 25000L)).thenReturn(true);
        when(orderWriter.markPaid(orderId)).thenReturn(1);

        mvc.perform(post("/api/payments/webhook/razorpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", sign(body))
                        .header("X-Razorpay-Event-Id", "rzp_evt_1")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.eventId").value("rzp_evt_1"));

        verify(orderWriter).markPaid(orderId);
    }

    @Test
    void badRazorpaySignatureReturns401() throws Exception {
        byte[] body = "{\"event\":\"payment.captured\"}".getBytes(StandardCharsets.UTF_8);

        mvc.perform(post("/api/payments/webhook/razorpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "deadbeef")
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_SIGNATURE"));
    }

    @Test
    void replayedRazorpayEventReturns409() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = capturedJson(orderId, 25000L).getBytes(StandardCharsets.UTF_8);

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert("rzp_dup", orderId, 25000L)).thenReturn(false);

        mvc.perform(post("/api/payments/webhook/razorpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", sign(body))
                        .header("X-Razorpay-Event-Id", "rzp_dup")
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_PAYMENT_EVENT"));
    }

    @Test
    void amountMismatchReturns400() throws Exception {
        UUID orderId = UUID.randomUUID();
        byte[] body = capturedJson(orderId, 100L).getBytes(StandardCharsets.UTF_8);

        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(placedOrder(orderId, 25000L)));
        when(paymentEventStore.tryInsert("rzp_evt_bad", orderId, 100L)).thenReturn(true);

        mvc.perform(post("/api/payments/webhook/razorpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", sign(body))
                        .header("X-Razorpay-Event-Id", "rzp_evt_bad")
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("AMOUNT_MISMATCH"));
    }

    @Test
    void unhandledEventTypeReturns200Ignored() throws Exception {
        byte[] body = "{\"event\":\"payment.authorized\"}".getBytes(StandardCharsets.UTF_8);

        mvc.perform(post("/api/payments/webhook/razorpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", sign(body))
                        .header("X-Razorpay-Event-Id", "rzp_auth_1")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED"));
    }
}
