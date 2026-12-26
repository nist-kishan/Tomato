package com.tomato.payment;

import com.tomato.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Verifies HMAC-SHA256 signatures computed over "<timestamp>.<rawBody>"
 * using constant-time comparison and rejects timestamps outside a 5-minute window.
 */
@Component
public class HmacWebhookSignatureVerifier implements WebhookSignatureVerifier {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final Duration MAX_SKEW = Duration.ofMinutes(5);

    private final byte[] secretBytes;
    private final Clock clock;

    @Autowired
    public HmacWebhookSignatureVerifier(@Value("${tomato.payment.webhook-secret}") String secret) {
        this(secret, Clock.systemUTC());
    }

    public HmacWebhookSignatureVerifier(String secret, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("PAYMENT_WEBHOOK_SECRET must not be blank");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    @Override
    public void verify(String timestampHeader, String signatureHeader, byte[] rawBody) {
        if (timestampHeader == null || timestampHeader.isBlank()
                || signatureHeader == null || signatureHeader.isBlank()
                || rawBody == null) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "Missing webhook signature or timestamp");
        }

        long epochSeconds = parseTimestamp(timestampHeader.trim());
        Instant now = clock.instant();
        Instant provided = Instant.ofEpochSecond(epochSeconds);
        if (Duration.between(provided, now).abs().compareTo(MAX_SKEW) > 0) {
            throw ApiException.unauthorized("STALE_TIMESTAMP", "Webhook timestamp is outside the 5-minute window");
        }

        byte[] expected = computeHmac(timestampHeader.trim(), rawBody);
        byte[] actual = parseSignatureHex(signatureHeader.trim());
        if (!MessageDigest.isEqual(expected, actual)) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "Webhook signature verification failed");
        }
    }

    public byte[] computeHmac(String timestamp, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secretBytes, HMAC_ALGORITHM));
            mac.update(timestamp.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '.');
            mac.update(rawBody);
            return mac.doFinal();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 computation failed", ex);
        }
    }

    private static long parseTimestamp(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            throw ApiException.unauthorized("INVALID_TIMESTAMP", "Invalid webhook timestamp");
        }
    }

    private static byte[] parseSignatureHex(String header) {
        String normalized = header.startsWith("sha256=") ? header.substring("sha256=".length()) : header;
        try {
            return HexFormat.of().parseHex(normalized);
        } catch (IllegalArgumentException ex) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "Webhook signature must be hex-encoded");
        }
    }
}
