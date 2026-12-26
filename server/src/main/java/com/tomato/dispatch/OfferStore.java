package com.tomato.dispatch;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface OfferStore {
    Optional<OfferRecord> findById(UUID offerId);

    List<OfferRecord> findPendingByRider(UUID riderId, Instant now);

    Set<UUID> findOfferedRiderIds(UUID orderId);

    void insertPendingOffer(OfferRecord offer);

    /**
     * Conditionally marks offer ACCEPTED if matching rider, PENDING, and unexpired.
     *
     * @return number of rows updated (1 on success, 0 on conflict/timeout)
     */
    int acceptIfPendingAndUnexpired(UUID offerId, UUID riderId, Instant now);

    /**
     * Conditionally marks offer EXPIRED only if still PENDING.
     *
     * @return number of rows updated
     */
    int expireIfPending(UUID offerId);

    /**
     * Expires any stale PENDING offers (expires_at <= now) for the given order
     * and returns the rider IDs whose slots must be released.
     */
    List<UUID> expireStalePendingForOrder(UUID orderId, Instant now);

    List<OfferRecord> findExpiredPendingOffers(Instant now, int limit);
}
