package com.tomato.order;

import java.util.Optional;
import java.util.UUID;

public interface IdempotencyStore {

    record Entry(UUID customerId, String key, String requestHash, UUID orderId) {
    }

    Optional<Entry> find(UUID customerId, String key);

    void save(UUID customerId, String key, String requestHash, UUID orderId);
}
