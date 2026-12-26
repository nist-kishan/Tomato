package com.tomato.common;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Fails fast on startup in production profile if required secrets are missing,
 * too short, or still set to development placeholders.
 */
@Component
@Profile("prod")
public class ProductionSecretValidator {

    private static final Set<String> FORBIDDEN_DEFAULTS = Set.of(
            "change-me-to-a-random-256-bit-secret-key-at-least-32-chars",
            "change-me-webhook-secret",
            "dev-jwt-secret-must-be-at-least-32-chars-long"
    );

    private final String jwtSecret;
    private final String webhookSecret;

    public ProductionSecretValidator(
            @Value("${tomato.jwt.secret:}") String jwtSecret,
            @Value("${tomato.payment.webhook-secret:}") String webhookSecret) {
        this.jwtSecret = jwtSecret == null ? "" : jwtSecret.trim();
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
    }

    @PostConstruct
    public void validate() {
        if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32 || FORBIDDEN_DEFAULTS.contains(jwtSecret)) {
            throw new IllegalStateException("Production JWT_SECRET must be set to a unique secret >= 32 bytes");
        }
        if (webhookSecret.isBlank() || FORBIDDEN_DEFAULTS.contains(webhookSecret)) {
            throw new IllegalStateException("Production PAYMENT_WEBHOOK_SECRET must be set to a non-default secret");
        }
    }
}
