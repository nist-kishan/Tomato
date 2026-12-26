package com.tomato.dispatch;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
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

    private final JdbcClient jdbc;

    public DispatchRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<DispatchJobRecord> claimDueJob(Instant now) {
        return jdbc.sql("""
                        SELECT id, order_id, run_at, attempts
                        FROM dispatch_jobs
                        WHERE run_at <= :now
                        ORDER BY run_at ASC
                        LIMIT 1
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("now", toOdt(now))
                .query((rs, rowNum) -> new DispatchJobRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("order_id", UUID.class),
                        rs.getObject("run_at", OffsetDateTime.class).toInstant(),
                        rs.getInt("attempts")
                ))
                .optional();
    }

    @Override
    public void rescheduleJob(UUID jobId, Instant nextRunAt) {
        jdbc.sql("""
                        UPDATE dispatch_jobs
                        SET run_at = :runAt,
                            attempts = attempts + 1
                        WHERE id = :id
                        """)
                .param("id", jobId)
                .param("runAt", toOdt(nextRunAt))
                .update();
    }

    @Override
    public void rescheduleByOrderId(UUID orderId, Instant nextRunAt) {
        jdbc.sql("""
                        UPDATE dispatch_jobs
                        SET run_at = :runAt
                        WHERE order_id = :orderId
                        """)
                .param("orderId", orderId)
                .param("runAt", toOdt(nextRunAt))
                .update();
    }

    @Override
    public void deleteByOrderId(UUID orderId) {
        jdbc.sql("DELETE FROM dispatch_jobs WHERE order_id = :orderId")
                .param("orderId", orderId)
                .update();
    }

    @Override
    public Optional<OfferRecord> findById(UUID offerId) {
        return jdbc.sql("""
                        SELECT id, order_id, rider_id, status, expires_at, created_at
                        FROM offers
                        WHERE id = :id
                        """)
                .param("id", offerId)
                .query(this::mapOffer)
                .optional();
    }

    @Override
    public List<OfferRecord> findPendingByRider(UUID riderId, Instant now) {
        return jdbc.sql("""
                        SELECT id, order_id, rider_id, status, expires_at, created_at
                        FROM offers
                        WHERE rider_id = :riderId
                          AND status = 'PENDING'
                          AND expires_at > :now
                        ORDER BY created_at DESC
                        """)
                .param("riderId", riderId)
                .param("now", toOdt(now))
                .query(this::mapOffer)
                .list();
    }

    @Override
    public Set<UUID> findOfferedRiderIds(UUID orderId) {
        List<UUID> ids = jdbc.sql("SELECT rider_id FROM offers WHERE order_id = :orderId")
                .param("orderId", orderId)
                .query((rs, rowNum) -> rs.getObject("rider_id", UUID.class))
                .list();
        return new HashSet<>(ids);
    }

    @Override
    public void insertPendingOffer(OfferRecord offer) {
        jdbc.sql("""
                        INSERT INTO offers (id, order_id, rider_id, status, expires_at)
                        VALUES (:id, :orderId, :riderId, 'PENDING', :expiresAt)
                        """)
                .param("id", offer.id())
                .param("orderId", offer.orderId())
                .param("riderId", offer.riderId())
                .param("expiresAt", toOdt(offer.expiresAt()))
                .update();
    }

    @Override
    public int acceptIfPendingAndUnexpired(UUID offerId, UUID riderId, Instant now) {
        return jdbc.sql("""
                        UPDATE offers
                        SET status = 'ACCEPTED'
                        WHERE id = :offerId
                          AND rider_id = :riderId
                          AND status = 'PENDING'
                          AND expires_at > :now
                        """)
                .param("offerId", offerId)
                .param("riderId", riderId)
                .param("now", toOdt(now))
                .update();
    }

    @Override
    public int expireIfPending(UUID offerId) {
        return jdbc.sql("""
                        UPDATE offers
                        SET status = 'EXPIRED'
                        WHERE id = :offerId
                          AND status = 'PENDING'
                        """)
                .param("offerId", offerId)
                .update();
    }

    @Override
    public List<UUID> expireStalePendingForOrder(UUID orderId, Instant now) {
        return jdbc.sql("""
                        UPDATE offers
                        SET status = 'EXPIRED'
                        WHERE order_id = :orderId
                          AND status = 'PENDING'
                          AND expires_at <= :now
                        RETURNING rider_id
                        """)
                .param("orderId", orderId)
                .param("now", toOdt(now))
                .query((rs, rowNum) -> rs.getObject("rider_id", UUID.class))
                .list();
    }

    @Override
    public List<OfferRecord> findExpiredPendingOffers(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT id, order_id, rider_id, status, expires_at, created_at
                        FROM offers
                        WHERE status = 'PENDING'
                          AND expires_at <= :now
                        ORDER BY expires_at ASC
                        LIMIT :limit
                        """)
                .param("now", toOdt(now))
                .param("limit", limit)
                .query(this::mapOffer)
                .list();
    }

    @Override
    public boolean tryReserveSlot(UUID riderId) {
        int rows = jdbc.sql("""
                        UPDATE riders
                        SET load = load + 1
                        WHERE user_id = :riderId
                          AND load < capacity
                        """)
                .param("riderId", riderId)
                .update();
        return rows == 1;
    }

    @Override
    public void releaseSlot(UUID riderId) {
        jdbc.sql("""
                        UPDATE riders
                        SET load = load - 1
                        WHERE user_id = :riderId
                          AND load > 0
                        """)
                .param("riderId", riderId)
                .update();
    }

    @Override
    public int assignRiderIfReady(UUID orderId, UUID riderId) {
        return jdbc.sql("""
                        UPDATE orders
                        SET rider_id = :riderId,
                            version = version + 1,
                            updated_at = now()
                        WHERE id = :orderId
                          AND rider_id IS NULL
                          AND status = 'READY'
                        """)
                .param("orderId", orderId)
                .param("riderId", riderId)
                .update();
    }

    @Override
    public Optional<RestaurantCoords> getRestaurantCoords(UUID restaurantId) {
        return jdbc.sql("SELECT lat, lng FROM restaurants WHERE user_id = :id")
                .param("id", restaurantId)
                .query((rs, rowNum) -> new RestaurantCoords(rs.getDouble("lat"), rs.getDouble("lng")))
                .optional();
    }

    private OfferRecord mapOffer(ResultSet rs, int rowNum) throws SQLException {
        return new OfferRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("order_id", UUID.class),
                rs.getObject("rider_id", UUID.class),
                OfferStatus.valueOf(rs.getString("status")),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()
        );
    }

    private static OffsetDateTime toOdt(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
