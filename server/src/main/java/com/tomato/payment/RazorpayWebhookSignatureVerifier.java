package com.tomato.payment;

import com.tomato.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Verifies Razorpay's official HMAC-SHA256 webhook signature (X-Razorpay-Signature)
 * computed over the raw request body bytes using constant-time comparison.
 */
@Component
public class RazorpayWebhookSignatureVerifier {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private final String secret;

    public RazorpayWebhookSignatureVerifier(
            @Value("${tomato.payment.razorpay-webhook-secret:}") String secret) {
        this.secret = secret == null ? "" : secret.trim();
    }

    public void verify(String signatureHeader, byte[] rawBody) {
        if (secret.isEmpty()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "RAZORPAY_NOT_CONFIGURED",
                    "RAZORPAY_WEBHOOK_SECRET is not configured"
            );
        }
        if (signatureHeader == null || signatureHeader.isBlank() || rawBody == null) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "Missing Razorpay webhook signature");
        }

        byte[] expected = computeHmac(rawBody);
        byte[] actual = parseHex(signatureHeader.trim());
        if (!MessageDigest.isEqual(expected, actual)) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "Razorpay webhook signature verification failed");
        }
    }

    public byte[] computeHmac(byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return mac.doFinal(rawBody);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 computation failed", ex);
        }
    }

    private static byte[] parseHex(String hex) {
        try {
            return HexFormat.of().parseHex(hex);
        } catch (IllegalArgumentException ex) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "Razorpay signature must be hex-encoded");
        }
    }
}
