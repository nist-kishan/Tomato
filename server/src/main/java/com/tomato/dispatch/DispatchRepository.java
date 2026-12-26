package com.tomato.dispatch;

import com.tomato.auth.RestaurantEntity;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class DispatchRepository
        implements DispatchJobStore, OfferStore, RiderCapacityStore, OrderAssignmentStore {

    private final EntityManager em;

    public DispatchRepository(EntityManager em) {
        this.em = em;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<DispatchJobRecord> claimDueJob(Instant now) {
        List<DispatchJobEntity> rows = em.createNativeQuery("""
                        SELECT id, order_id, run_at, attempts, created_at
                        FROM dispatch_jobs
                        WHERE run_at <= :now
                        ORDER BY run_at ASC
                        LIMIT 1
                        FOR UPDATE SKIP LOCKED
                        """, DispatchJobEntity.class)
                .setParameter("now", toOdt(now))
                .getResultList();
        return rows.stream().findFirst().map(DispatchJobEntity::toRecord);
    }

    @Override
    public void rescheduleJob(UUID jobId, Instant nextRunAt) {
        em.createNativeQuery("""
                        UPDATE dispatch_jobs
                        SET run_at = :runAt,
                            attempts = attempts + 1
                        WHERE id = :id
                        """)
                .setParameter("id", jobId)
                .setParameter("runAt", toOdt(nextRunAt))
                .executeUpdate();
    }

    @Override
    public void rescheduleByOrderId(UUID orderId, Instant nextRunAt) {
        em.createNativeQuery("""
                        UPDATE dispatch_jobs
                        SET run_at = :runAt
                        WHERE order_id = :orderId
                        """)
                .setParameter("orderId", orderId)
                .setParameter("runAt", toOdt(nextRunAt))
                .executeUpdate();
    }

    @Override
    public void deleteByOrderId(UUID orderId) {
        em.createNativeQuery("DELETE FROM dispatch_jobs WHERE order_id = :orderId")
                .setParameter("orderId", orderId)
                .executeUpdate();
    }

    @Override
    public Optional<OfferRecord> findById(UUID offerId) {
        return Optional.ofNullable(em.find(OfferEntity.class, offerId))
                .map(OfferEntity::toRecord);
    }

    @Override
    public List<OfferRecord> findPendingByRider(UUID riderId, Instant now) {
        return em.createQuery("""
                        SELECT o FROM OfferEntity o
                        WHERE o.riderId = :riderId
                          AND o.status = :status
                          AND o.expiresAt > :now
                        ORDER BY o.createdAt DESC
                        """, OfferEntity.class)
                .setParameter("riderId", riderId)
                .setParameter("status", OfferStatus.PENDING)
                .setParameter("now", now)
                .getResultList()
                .stream()
                .map(OfferEntity::toRecord)
                .toList();
    }

    @Override
    public Set<UUID> findOfferedRiderIds(UUID orderId) {
        List<UUID> ids = em.createQuery(
                        "SELECT o.riderId FROM OfferEntity o WHERE o.orderId = :orderId", UUID.class)
                .setParameter("orderId", orderId)
                .getResultList();
        return new HashSet<>(ids);
    }

    @Override
    public void insertPendingOffer(OfferRecord offer) {
        em.persist(new OfferEntity(
                offer.id(),
                offer.orderId(),
                offer.riderId(),
                OfferStatus.PENDING,
                offer.expiresAt()
        ));
        em.flush();
    }

    @Override
    public int acceptIfPendingAndUnexpired(UUID offerId, UUID riderId, Instant now) {
        int rows = em.createNativeQuery("""
                        UPDATE offers
                        SET status = 'ACCEPTED'
                        WHERE id = :offerId
                          AND rider_id = :riderId
                          AND status = 'PENDING'
                          AND expires_at > :now
                        """)
                .setParameter("offerId", offerId)
                .setParameter("riderId", riderId)
                .setParameter("now", toOdt(now))
                .executeUpdate();
        if (rows > 0) {
            em.flush();
            em.clear();
        }
        return rows;
    }

    @Override
    public int expireIfPending(UUID offerId) {
        int rows = em.createNativeQuery("""
                        UPDATE offers
                        SET status = 'EXPIRED'
                        WHERE id = :offerId
                          AND status = 'PENDING'
                        """)
                .setParameter("offerId", offerId)
                .executeUpdate();
        if (rows > 0) {
            em.flush();
            em.clear();
        }
        return rows;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<UUID> expireStalePendingForOrder(UUID orderId, Instant now) {
        return em.createNativeQuery("""
                        UPDATE offers
                        SET status = 'EXPIRED'
                        WHERE order_id = :orderId
                          AND status = 'PENDING'
                          AND expires_at <= :now
                        RETURNING rider_id
                        """)
                .setParameter("orderId", orderId)
                .setParameter("now", toOdt(now))
                .getResultList();
    }

    @Override
    public List<OfferRecord> findExpiredPendingOffers(Instant now, int limit) {
        return em.createQuery("""
                        SELECT o FROM OfferEntity o
                        WHERE o.status = :status
                          AND o.expiresAt <= :now
                        ORDER BY o.expiresAt ASC
                        """, OfferEntity.class)
                .setParameter("status", OfferStatus.PENDING)
                .setParameter("now", now)
                .setMaxResults(limit)
                .getResultList()
                .stream()
                .map(OfferEntity::toRecord)
                .toList();
    }

    @Override
    public boolean tryReserveSlot(UUID riderId) {
        int rows = em.createNativeQuery("""
                        UPDATE riders
                        SET load = load + 1
                        WHERE user_id = :riderId
                          AND load < capacity
                        """)
                .setParameter("riderId", riderId)
                .executeUpdate();
        return rows == 1;
    }

    @Override
    public void releaseSlot(UUID riderId) {
        em.createNativeQuery("""
                        UPDATE riders
                        SET load = load - 1
                        WHERE user_id = :riderId
                          AND load > 0
                        """)
                .setParameter("riderId", riderId)
                .executeUpdate();
    }

    @Override
    public int assignRiderIfReady(UUID orderId, UUID riderId) {
        int rows = em.createNativeQuery("""
                        UPDATE orders
                        SET rider_id = :riderId,
                            version = version + 1,
                            updated_at = now()
                        WHERE id = :orderId
                          AND rider_id IS NULL
                          AND status = 'READY'
                        """)
                .setParameter("orderId", orderId)
                .setParameter("riderId", riderId)
                .executeUpdate();
        if (rows > 0) {
            em.flush();
            em.clear();
        }
        return rows;
    }

    @Override
    public Optional<RestaurantCoords> getRestaurantCoords(UUID restaurantId) {
        return Optional.ofNullable(em.find(RestaurantEntity.class, restaurantId))
                .map(r -> new RestaurantCoords(r.getLat(), r.getLng()));
    }

    private static OffsetDateTime toOdt(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
