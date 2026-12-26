package com.tomato.order;

import java.time.Instant;
import java.util.UUID;

public record OrderRecord(
        UUID id,
        UUID customerId,
        UUID restaurantId,
        UUID riderId,
        OrderStatus status,
        PaymentStatus paymentStatus,
        long total,
        double dropLat,
        double dropLng,
        int version,
        Instant createdAt,
        Instant updatedAt
) {
}
