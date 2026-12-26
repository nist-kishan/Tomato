package com.tomato.dispatch;

import java.util.Optional;
import java.util.UUID;

public interface OrderAssignmentStore {
    /**
     * Conditionally assigns a rider if the order is READY and unassigned.
     *
     * @return number of rows updated (1 on success, 0 on conflict)
     */
    int assignRiderIfReady(UUID orderId, UUID riderId);

    Optional<RestaurantCoords> getRestaurantCoords(UUID restaurantId);
}
