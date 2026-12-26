package com.tomato.dispatch;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Handles rider offer listing, atomic acceptance, and timeout expiry.
 * Enforces consistent lock ordering everywhere: order -> offer -> rider.
 */
@Service
public class OfferService {

    private final OfferStore offerStore;
    private final OrderReader orderReader;
    private final OrderWriter orderWriter;
    private final OrderAssignmentStore assignmentStore;
    private final RiderCapacityStore capacityStore;
    private final DispatchJobStore jobStore;

    public OfferService(
            OfferStore offerStore,
            OrderReader orderReader,
            OrderWriter orderWriter,
            OrderAssignmentStore assignmentStore,
            RiderCapacityStore capacityStore,
            DispatchJobStore jobStore) {
        this.offerStore = offerStore;
        this.orderReader = orderReader;
        this.orderWriter = orderWriter;
        this.assignmentStore = assignmentStore;
        this.capacityStore = capacityStore;
        this.jobStore = jobStore;
    }

    public List<OfferRecord> listPendingOffers(AuthPrincipal actor, Instant now) {
        if (actor.role() != Role.RIDER) {
            throw ApiException.forbidden("RIDER_REQUIRED", "Only riders can list their offers");
        }
        return offerStore.findPendingByRider(actor.userId(), now);
    }

    @Transactional
    public OfferRecord acceptOffer(AuthPrincipal actor, UUID offerId, Instant now) {
        if (actor.role() != Role.RIDER) {
            throw ApiException.forbidden("RIDER_REQUIRED", "Only riders can accept offers");
        }

        OfferRecord offer = offerStore.findById(offerId)
                .orElseThrow(() -> ApiException.notFound("OFFER_NOT_FOUND", "Offer not found"));

        // Lock order row first to prevent deadlocks (order -> offer -> rider).
        orderReader.findByIdForUpdate(offer.orderId())
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));

        int offerRows = offerStore.acceptIfPendingAndUnexpired(offerId, actor.userId(), now);
        if (offerRows == 0) {
            throw ApiException.conflict("OFFER_UNAVAILABLE", "Offer is expired, already handled, or belongs to another rider");
        }

        int orderRows = assignmentStore.assignRiderIfReady(offer.orderId(), actor.userId());
        if (orderRows == 0) {
            throw ApiException.conflict("ORDER_UNAVAILABLE", "Order is already assigned or no longer READY");
        }

        jobStore.deleteByOrderId(offer.orderId());
        orderWriter.insertEvent(offer.orderId(), "OFFER_ACCEPTED",
                "{\"offerId\":\"" + offerId + "\",\"riderId\":\"" + actor.userId() + "\"}");

        return new OfferRecord(
                offer.id(),
                offer.orderId(),
                offer.riderId(),
                OfferStatus.ACCEPTED,
                offer.expiresAt(),
                offer.createdAt()
        );
    }

    @Transactional
    public int expireOverdueOffers(Instant now, int batchLimit) {
        List<OfferRecord> overdue = offerStore.findExpiredPendingOffers(now, batchLimit);
        int expiredCount = 0;
        for (OfferRecord offer : overdue) {
            // Lock order first to preserve lock ordering (order -> offer -> rider).
            orderReader.findByIdForUpdate(offer.orderId());
            int rows = offerStore.expireIfPending(offer.id());
            if (rows == 1) {
                capacityStore.releaseSlot(offer.riderId());
                jobStore.rescheduleByOrderId(offer.orderId(), now);
                orderWriter.insertEvent(offer.orderId(), "OFFER_EXPIRED",
                        "{\"offerId\":\"" + offer.id() + "\",\"riderId\":\"" + offer.riderId() + "\"}");
                expiredCount++;
            }
        }
        return expiredCount;
    }
}
