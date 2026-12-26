package com.tomato.dispatch;

import java.time.Instant;
import java.util.UUID;

public record OfferRecord(
        UUID id,
        UUID orderId,
        UUID riderId,
        OfferStatus status,
        Instant expiresAt,
        Instant createdAt
) {
}
