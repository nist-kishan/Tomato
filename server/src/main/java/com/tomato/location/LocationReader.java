package com.tomato.location;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LocationReader {

    record RiderLocation(UUID riderId, double lat, double lng) {
    }

    List<UUID> findNearestOnlineRiders(double lat, double lng, double radiusKm, Instant minSeenAt);

    Optional<RiderLocation> getRiderLocation(UUID riderId);
}
