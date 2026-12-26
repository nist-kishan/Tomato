package com.tomato.payment;

import com.tomato.common.ApiException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Payment webhook supporting the exact brief contract:
 *   Header: X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
 *   Body:   {"id": "...", "type": "payment.succeeded", "data": {"order_id": "...", "amount": ...}}
 *
 * Also accepts the legacy X-Tomato-Timestamp / X-Tomato-Signature headers for backwards compatibility.
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {

    private final PaymentWebhookService webhookService;

    public PaymentWebhookController(PaymentWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/webhook")
    public PaymentWebhookService.WebhookResult receiveWebhook(
            @RequestHeader(value = "X-Signature", required = false) String xSignature,
            @RequestHeader(value = "X-Tomato-Timestamp", required = false) String legacyTimestamp,
            @RequestHeader(value = "X-Tomato-Signature", required = false) String legacySignature,
            @RequestBody byte[] rawBody) {
        String timestamp = legacyTimestamp;
        String signature = legacySignature;

        if (xSignature != null && !xSignature.isBlank()) {
            String[] parsed = parseXSignature(xSignature);
            timestamp = parsed[0];
            signature = parsed[1];
        }

        return webhookService.handleWebhook(timestamp, signature, rawBody);
    }

    static String[] parseXSignature(String header) {
        String t = null;
        String v1 = null;
        for (String part : header.split(",")) {
            String trimmed = part.trim();
            if (trimmed.startsWith("t=")) {
                t = trimmed.substring(2).trim();
            } else if (trimmed.startsWith("v1=")) {
                v1 = trimmed.substring(3).trim();
            }
        }
        if (t == null || t.isEmpty() || v1 == null || v1.isEmpty()) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "X-Signature must contain t=<unix>,v1=<hex>");
        }
        return new String[]{t, v1};
    }
}
