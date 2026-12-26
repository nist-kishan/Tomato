package com.tomato.order;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class OrderRepository implements OrderReader, OrderWriter {

    private final EntityManager em;

    public OrderRepository(EntityManager em) {
        this.em = em;
    }

    @Override
    public Optional<OrderRecord> findById(UUID orderId) {
        OrderEntity entity = em.find(OrderEntity.class, orderId);
        return Optional.ofNullable(entity).map(OrderEntity::toRecord);
    }

    @Override
    public Optional<OrderRecord> findByIdForUpdate(UUID orderId) {
        OrderEntity entity = em.find(OrderEntity.class, orderId, LockModeType.PESSIMISTIC_WRITE);
        return Optional.ofNullable(entity).map(OrderEntity::toRecord);
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<OrderEventRecord> findEvents(UUID orderId) {
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT id, order_id, type, detail::text AS detail_json, created_at
                        FROM order_events
                        WHERE order_id = :orderId
                        ORDER BY created_at ASC
                        """)
                .setParameter("orderId", orderId)
                .getResultList();
        return rows.stream()
                .map(row -> new OrderEventRecord(
                        (UUID) row[0],
                        (UUID) row[1],
                        (String) row[2],
                        (String) row[3],
                        toInstant(row[4])
                ))
                .toList();
    }

    @Override
    public boolean restaurantExists(UUID restaurantId) {
        Long count = em.createQuery(
                        "SELECT COUNT(r) FROM RestaurantEntity r WHERE r.userId = :id", Long.class)
                .setParameter("id", restaurantId)
                .getSingleResult();
        return count != null && count > 0;
    }

    @Override
    public void insertOrder(OrderRecord order) {
        em.persist(new OrderEntity(
                order.id(),
                order.customerId(),
                order.restaurantId(),
                order.riderId(),
                order.status(),
                order.paymentStatus(),
                order.total(),
                order.dropLat(),
                order.dropLng(),
                order.version()
        ));
        em.flush();
    }

    @Override
    public int updateStatus(UUID orderId, OrderStatus expectedFrom, OrderStatus targetTo) {
        int rows = em.createNativeQuery("""
                        UPDATE orders
                        SET status = :targetTo,
                            version = version + 1,
                            updated_at = now()
                        WHERE id = :orderId AND status = :expectedFrom
                        """)
                .setParameter("orderId", orderId)
                .setParameter("expectedFrom", expectedFrom.name())
                .setParameter("targetTo", targetTo.name())
                .executeUpdate();
        if (rows > 0) {
            em.flush();
            em.clear();
        }
        return rows;
    }

    @Override
    public int markPaid(UUID orderId) {
        int rows = em.createNativeQuery("""
                        UPDATE orders
                        SET payment_status = 'PAID',
                            version = version + 1,
                            updated_at = now()
                        WHERE id = :orderId AND payment_status <> 'PAID'
                        """)
                .setParameter("orderId", orderId)
                .executeUpdate();
        if (rows > 0) {
            em.flush();
            em.clear();
        }
        return rows;
    }

    @Override
    public void insertEvent(UUID orderId, String type, String detailJson) {
        em.createNativeQuery("""
                        INSERT INTO order_events (id, order_id, type, detail)
                        VALUES (:id, :orderId, :type, CAST(:detail AS jsonb))
                        """)
                .setParameter("id", UUID.randomUUID())
                .setParameter("orderId", orderId)
                .setParameter("type", type)
                .setParameter("detail", detailJson)
                .executeUpdate();
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        return ((java.sql.Timestamp) value).toInstant();
    }
}
