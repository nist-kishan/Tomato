package com.tomato.tracking;

import com.tomato.dispatch.OrderAssignmentStore;
import com.tomato.dispatch.RestaurantCoords;
import com.tomato.location.LocationReader;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class TrackingSnapshotService {

    private final OrderReader orderReader;
    private final OrderAssignmentStore assignmentStore;
    private final LocationReader locationReader;
    private final EtaCalculator etaCalculator;

    public TrackingSnapshotService(
            OrderReader orderReader,
            OrderAssignmentStore assignmentStore,
            LocationReader locationReader,
            EtaCalculator etaCalculator) {
        this.orderReader = orderReader;
        this.assignmentStore = assignmentStore;
        this.locationReader = locationReader;
        this.etaCalculator = etaCalculator;
    }

    public record TrackingSnapshot(
            UUID orderId,
            OrderStatus status,
            UUID riderId,
            LocationReader.RiderLocation location,
            RestaurantCoords restaurantLocation,
            EtaCalculator.EtaEstimate eta,
            Instant timestamp
    ) {
    }

    public Optional<TrackingSnapshot> buildSnapshot(UUID orderId, Instant now) {
        Optional<OrderRecord> orderOpt = orderReader.findById(orderId);
        if (orderOpt.isEmpty()) {
            return Optional.empty();
        }
        OrderRecord order = orderOpt.get();
        RestaurantCoords restaurant = assignmentStore.getRestaurantCoords(order.restaurantId())
                .orElse(new RestaurantCoords(order.dropLat(), order.dropLng()));
        Optional<LocationReader.RiderLocation> riderLoc = order.riderId() == null
                ? Optional.empty()
                : locationReader.getRiderLocation(order.riderId());
        EtaCalculator.EtaEstimate eta = etaCalculator.estimate(order, restaurant, riderLoc, now);

        return Optional.of(new TrackingSnapshot(
                order.id(),
                order.status(),
                order.riderId(),
                riderLoc.orElse(null),
                restaurant,
                eta,
                now
        ));
    }
}
