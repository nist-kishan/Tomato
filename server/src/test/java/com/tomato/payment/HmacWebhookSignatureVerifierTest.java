package com.tomato.payment;

import com.tomato.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacWebhookSignatureVerifierTest {

    private static final String SECRET = "super-secret-webhook-key";
    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T10:00:00Z");

    private final HmacWebhookSignatureVerifier verifier =
            new HmacWebhookSignatureVerifier(SECRET, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

    private String sign(String timestamp, byte[] body) {
        return HexFormat.of().formatHex(verifier.computeHmac(timestamp, body));
    }

    @Test
    void validRawAndPrefixedSignaturesPass() {
        byte[] body = "{\"event_id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(FIXED_NOW.getEpochSecond());
        String sig = sign(ts, body);

        assertThatCode(() -> verifier.verify(ts, sig, body)).doesNotThrowAnyException();
        assertThatCode(() -> verifier.verify(ts, "sha256=" + sig, body)).doesNotThrowAnyException();
    }

    @Test
    void tamperedBodyReturns401() {
        byte[] original = "{\"event_id\":\"evt_1\",\"amount\":100}".getBytes(StandardCharsets.UTF_8);
        byte[] tampered = "{\"event_id\":\"evt_1\",\"amount\":999}".getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(FIXED_NOW.getEpochSecond());
        String sig = sign(ts, original);

        assertThatThrownBy(() -> verifier.verify(ts, sig, tampered))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void timestampOlderThan5MinutesReturns401() {
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        String staleTs = String.valueOf(FIXED_NOW.minusSeconds(301).getEpochSecond());
        String sig = sign(staleTs, body);

        assertThatThrownBy(() -> verifier.verify(staleTs, sig, body))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(api.getCode()).isEqualTo("STALE_TIMESTAMP");
                });
    }

    @Test
    void missingHeadersReturn401() {
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> verifier.verify(null, "abc", body))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }
}
