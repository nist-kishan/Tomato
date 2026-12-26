package com.tomato.dispatch;

import java.util.UUID;

public interface RiderCapacityStore {
    /**
     * Atomically reserves one capacity slot: load = load + 1 WHERE load < capacity.
     *
     * @return true if slot was reserved, false if rider is at capacity or not found
     */
    boolean tryReserveSlot(UUID riderId);

    /**
     * Atomically releases one capacity slot: load = load - 1 WHERE load > 0.
     */
    void releaseSlot(UUID riderId);
}
