package com.tomato.tracking;

import com.tomato.dispatch.RestaurantCoords;
import com.tomato.location.LocationReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Computes ETA using Haversine straight-line distance * 1.3 road factor / 20 km/h.
 * Before pickup, adds rider-to-restaurant travel time and remaining kitchen prep time.
 */
@Component
public class HaversineEtaCalculator implements EtaCalculator {

    static final double EARTH_RADIUS_KM = 6371.0;
    static final double ROAD_FACTOR = 1.3;
    static final double DEFAULT_SPEED_KMH = 20.0;
    static final long DEFAULT_PREP_MINUTES = 12L;

    @Override
    public EtaEstimate estimate(
            OrderRecord order,
            RestaurantCoords restaurant,
            Optional<LocationReader.RiderLocation> riderLocation,
            Instant now) {
        if (order.status() == OrderStatus.DELIVERED || order.status() == OrderStatus.CANCELLED) {
            return new EtaEstimate(0L, 0.0);
        }

        double restaurantToDropKm = roadDistanceKm(restaurant.lat(), restaurant.lng(), order.dropLat(), order.dropLng());

        if (order.status() == OrderStatus.PICKED_UP) {
            double remainingKm = riderLocation
                    .map(loc -> roadDistanceKm(loc.lat(), loc.lng(), order.dropLat(), order.dropLng()))
                    .orElse(restaurantToDropKm);
            return new EtaEstimate(travelMinutes(remainingKm), round2(remainingKm));
        }

        double riderToRestaurantKm = riderLocation
                .map(loc -> roadDistanceKm(loc.lat(), loc.lng(), restaurant.lat(), restaurant.lng()))
                .orElse(0.0);

        long remainingPrepMinutes = 0L;
        if (order.status() == OrderStatus.PLACED || order.status() == OrderStatus.ACCEPTED) {
            long elapsedMinutes = Math.max(0L, Duration.between(order.createdAt(), now).toMinutes());
            remainingPrepMinutes = Math.max(0L, DEFAULT_PREP_MINUTES - elapsedMinutes);
        }

        double totalKm = riderToRestaurantKm + restaurantToDropKm;
        long etaMinutes = Math.max(1L, travelMinutes(totalKm) + remainingPrepMinutes);
        return new EtaEstimate(etaMinutes, round2(totalKm));
    }

    static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    private static double roadDistanceKm(double lat1, double lng1, double lat2, double lng2) {
        return haversineKm(lat1, lng1, lat2, lng2) * ROAD_FACTOR;
    }

    private static long travelMinutes(double roadKm) {
        return Math.max(1L, Math.round((roadKm / DEFAULT_SPEED_KMH) * 60.0));
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
