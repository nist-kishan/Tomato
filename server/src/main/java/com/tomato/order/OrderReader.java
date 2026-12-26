package com.tomato.order;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderReader {
    Optional<OrderRecord> findById(UUID orderId);

    Optional<OrderRecord> findByIdForUpdate(UUID orderId);

    List<OrderEventRecord> findEvents(UUID orderId);

    boolean restaurantExists(UUID restaurantId);
}
