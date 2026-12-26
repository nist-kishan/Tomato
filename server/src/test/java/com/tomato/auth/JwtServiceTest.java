package com.tomato.auth;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String TEST_SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void issueAndParseRoundTrip() {
        JwtService jwtService = new JwtService(TEST_SECRET, 3600);
        UUID userId = UUID.randomUUID();

        String token = jwtService.issueToken(userId, "alice@tomato.dev", Role.CUSTOMER);
        Optional<AuthPrincipal> parsed = jwtService.parseToken(token);

        assertThat(parsed).isPresent();
        assertThat(parsed.get().userId()).isEqualTo(userId);
        assertThat(parsed.get().email()).isEqualTo("alice@tomato.dev");
        assertThat(parsed.get().role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void invalidTokenReturnsEmpty() {
        JwtService jwtService = new JwtService(TEST_SECRET, 3600);
        assertThat(jwtService.parseToken("not-a-valid-jwt")).isEmpty();
    }

    @Test
    void shortSecretThrows() {
        assertThatThrownBy(() -> new JwtService("too-short", 3600))
                .isInstanceOf(IllegalStateException.class);
    }
}
