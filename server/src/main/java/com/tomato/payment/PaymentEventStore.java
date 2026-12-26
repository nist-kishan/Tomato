package com.tomato.payment;

import java.util.UUID;

public interface PaymentEventStore {
    /**
     * Attempts to record a payment event idempotently.
     *
     * @return true if inserted, false if event_id already existed
     */
    boolean tryInsert(String eventId, UUID orderId, long amount);
}
