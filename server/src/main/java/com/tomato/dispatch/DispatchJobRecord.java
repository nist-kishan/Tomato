package com.tomato.dispatch;

import java.time.Instant;
import java.util.UUID;

public record DispatchJobRecord(
        UUID id,
        UUID orderId,
        Instant runAt,
        int attempts
) {
}
