package com.tomato.payment;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record PaymentWebhookPayload(
        @JsonProperty("event_id") String eventId,
        @JsonProperty("order_id") UUID orderId,
        long amount
) {
}
