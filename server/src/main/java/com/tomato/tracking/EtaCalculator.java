package com.tomato.tracking;

import com.tomato.dispatch.RestaurantCoords;
import com.tomato.location.LocationReader;
import com.tomato.order.OrderRecord;

import java.time.Instant;
import java.util.Optional;

public interface EtaCalculator {

    record EtaEstimate(long minutes, double remainingDistanceKm) {
    }

    EtaEstimate estimate(
            OrderRecord order,
            RestaurantCoords restaurant,
            Optional<LocationReader.RiderLocation> riderLocation,
            Instant now
    );
}
