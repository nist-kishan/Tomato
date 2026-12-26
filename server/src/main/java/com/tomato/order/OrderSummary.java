package com.tomato.order;

import java.time.Instant;
import java.util.UUID;

public record OrderSummary(
        UUID id,
        UUID customerId,
        UUID restaurantId,
        String restaurantName,
        UUID riderId,
        OrderStatus status,
        PaymentStatus paymentStatus,
        long total,
        double dropLat,
        double dropLng,
        Instant createdAt,
        Instant updatedAt
) {
}
