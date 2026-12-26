package com.tomato.order;

import java.time.Instant;
import java.util.UUID;

public record OrderEventRecord(
        UUID id,
        UUID orderId,
        String type,
        String detailJson,
        Instant createdAt
) {
}
