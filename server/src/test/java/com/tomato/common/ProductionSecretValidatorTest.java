package com.tomato.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecretValidatorTest {

    @Test
    void rejectsDefaultOrShortSecretsInProd() {
        assertThatThrownBy(() -> new ProductionSecretValidator(
                "change-me-to-a-random-256-bit-secret-key-at-least-32-chars",
                "real-webhook-secret"
        ).validate()).isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> new ProductionSecretValidator(
                "short",
                "real-webhook-secret"
        ).validate()).isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> new ProductionSecretValidator(
                "a-very-strong-production-jwt-secret-key-at-least-32-chars",
                "change-me-webhook-secret"
        ).validate()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void acceptsStrongUniqueSecretsInProd() {
        assertThatCode(() -> new ProductionSecretValidator(
                "prod-jwt-secret-0123456789abcdef0123456789abcdef",
                "whsec_prod_unique_value"
        ).validate()).doesNotThrowAnyException();
    }
}
