package com.tomato.dispatch;

import com.tomato.location.LocationReader;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.OrderWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Core dispatch worker matching PLAN.md section 4:
 * 1. Claim due job with SKIP LOCKED
 * 2. GEOSEARCH nearest online riders (3 km, widening to 8 km)
 * 3. Skip riders already offered this order
 * 4. Reserve a slot atomically (load = load + 1 WHERE load < capacity)
 * 5. Insert PENDING offer expiring in 30s and reschedule job to expires_at
 * 6. If no rider found, retry after a few seconds
 */
@Service
public class DispatchWorkerService {

    static final double INITIAL_RADIUS_KM = 3.0;
    static final double EXPANDED_RADIUS_KM = 8.0;
    static final Duration OFFER_TTL = Duration.ofSeconds(30);
    static final Duration RETRY_DELAY = Duration.ofSeconds(5);
    static final Duration ONLINE_WINDOW = Duration.ofSeconds(60);

    private final DispatchJobStore jobStore;
    private final OfferStore offerStore;
    private final RiderCapacityStore capacityStore;
    private final OrderAssignmentStore assignmentStore;
    private final OrderReader orderReader;
    private final OrderWriter orderWriter;
    private final LocationReader locationReader;

    public DispatchWorkerService(
            DispatchJobStore jobStore,
            OfferStore offerStore,
            RiderCapacityStore capacityStore,
            OrderAssignmentStore assignmentStore,
            OrderReader orderReader,
            OrderWriter orderWriter,
            LocationReader locationReader) {
        this.jobStore = jobStore;
        this.offerStore = offerStore;
        this.capacityStore = capacityStore;
        this.assignmentStore = assignmentStore;
        this.orderReader = orderReader;
        this.orderWriter = orderWriter;
        this.locationReader = locationReader;
    }

    /**
     * Claims and processes at most one due dispatch job.
     *
     * @return the newly created offer if one was dispatched, otherwise empty
     */
    @Transactional
    public Optional<OfferRecord> processNextJob(Instant now) {
        Optional<DispatchJobRecord> claimed = jobStore.claimDueJob(now);
        if (claimed.isEmpty()) {
            return Optional.empty();
        }

        DispatchJobRecord job = claimed.get();
        Optional<OrderRecord> orderOpt = orderReader.findByIdForUpdate(job.orderId());
        if (orderOpt.isEmpty()) {
            jobStore.deleteByOrderId(job.orderId());
            return Optional.empty();
        }

        OrderRecord order = orderOpt.get();
        if (order.status() != OrderStatus.READY || order.riderId() != null) {
            jobStore.deleteByOrderId(order.id());
            return Optional.empty();
        }

        // First expire any stale pending offer still lingering on this order before offering again.
        // Order row is already locked FOR UPDATE above, preserving lock order: order -> offer -> rider.
        List<UUID> staleRiders = offerStore.expireStalePendingForOrder(order.id(), now);
        for (UUID staleRiderId : staleRiders) {
            capacityStore.releaseSlot(staleRiderId);
            orderWriter.insertEvent(order.id(), "OFFER_EXPIRED",
                    "{\"riderId\":\"" + staleRiderId + "\",\"source\":\"worker\"}");
        }

        Set<UUID> alreadyOffered = offerStore.findOfferedRiderIds(order.id());
        Optional<RestaurantCoords> coordsOpt = assignmentStore.getRestaurantCoords(order.restaurantId());
        if (coordsOpt.isEmpty()) {
            jobStore.rescheduleJob(job.id(), now.plus(RETRY_DELAY));
            return Optional.empty();
        }

        RestaurantCoords coords = coordsOpt.get();
        Instant minSeenAt = now.minus(ONLINE_WINDOW);

        Optional<OfferRecord> offered = tryOfferWithinRadius(order, coords, INITIAL_RADIUS_KM, minSeenAt, alreadyOffered, now);
        if (offered.isEmpty()) {
            offered = tryOfferWithinRadius(order, coords, EXPANDED_RADIUS_KM, minSeenAt, alreadyOffered, now);
        }
        // If every online rider in range has already been offered once, start a new round
        // rather than starving the order indefinitely.
        if (offered.isEmpty() && !alreadyOffered.isEmpty()) {
            offered = tryOfferWithinRadius(order, coords, EXPANDED_RADIUS_KM, minSeenAt, Set.of(), now);
        }

        if (offered.isPresent()) {
            OfferRecord offer = offered.get();
            jobStore.rescheduleJob(job.id(), offer.expiresAt());
            orderWriter.insertEvent(order.id(), "OFFER_SENT",
                    "{\"offerId\":\"" + offer.id() + "\",\"riderId\":\"" + offer.riderId() + "\"}");
            return offered;
        }

        jobStore.rescheduleJob(job.id(), now.plus(RETRY_DELAY));
        return Optional.empty();
    }

    private Optional<OfferRecord> tryOfferWithinRadius(
            OrderRecord order,
            RestaurantCoords coords,
            double radiusKm,
            Instant minSeenAt,
            Set<UUID> alreadyOffered,
            Instant now) {
        List<UUID> candidates = locationReader.findNearestOnlineRiders(coords.lat(), coords.lng(), radiusKm, minSeenAt);
        for (UUID riderId : candidates) {
            if (alreadyOffered.contains(riderId)) {
                continue;
            }
            if (!capacityStore.tryReserveSlot(riderId)) {
                continue;
            }
            OfferRecord offer = new OfferRecord(
                    UUID.randomUUID(),
                    order.id(),
                    riderId,
                    OfferStatus.PENDING,
                    now.plus(OFFER_TTL),
                    now
            );
            offerStore.insertPendingOffer(offer);
            return Optional.of(offer);
        }
        return Optional.empty();
    }
}
