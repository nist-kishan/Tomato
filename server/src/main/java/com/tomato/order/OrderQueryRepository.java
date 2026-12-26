package com.tomato.order;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.RestaurantEntity;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Role-scoped read queries against PostgreSQL orders joined with restaurants.
 * Every query derives scope strictly from the authenticated principal.
 */
@Repository
public class OrderQueryRepository {

    private final EntityManager em;

    public OrderQueryRepository(EntityManager em) {
        this.em = em;
    }

    @SuppressWarnings("unchecked")
    public List<OrderSummary> findForActor(AuthPrincipal actor) {
        String baseSelect = """
                SELECT o.id, o.customer_id, o.restaurant_id, r.name AS restaurant_name,
                       o.rider_id, o.status, o.payment_status, o.total,
                       o.drop_lat, o.drop_lng, o.created_at, o.updated_at
                FROM orders o
                JOIN restaurants r ON r.user_id = o.restaurant_id
                """;

        List<Object[]> rows = switch (actor.role()) {
            case ADMIN -> em.createNativeQuery(baseSelect + " ORDER BY o.created_at DESC LIMIT 100")
                    .getResultList();
            case CUSTOMER -> em.createNativeQuery(
                            baseSelect + " WHERE o.customer_id = :userId ORDER BY o.created_at DESC LIMIT 100")
                    .setParameter("userId", actor.userId())
                    .getResultList();
            case RESTAURANT -> em.createNativeQuery(
                            baseSelect + " WHERE o.restaurant_id = :userId ORDER BY o.created_at DESC LIMIT 100")
                    .setParameter("userId", actor.userId())
                    .getResultList();
            case RIDER -> em.createNativeQuery(
                            baseSelect + " WHERE o.rider_id = :userId ORDER BY o.created_at DESC LIMIT 100")
                    .setParameter("userId", actor.userId())
                    .getResultList();
        };

        return rows.stream().map(OrderQueryRepository::mapSummary).toList();
    }

    public List<RestaurantSummary> findAllRestaurants() {
        return em.createQuery(
                        "SELECT r FROM RestaurantEntity r ORDER BY r.name ASC", RestaurantEntity.class)
                .setMaxResults(200)
                .getResultList()
                .stream()
                .map(r -> new RestaurantSummary(r.getUserId(), r.getName(), r.getLat(), r.getLng()))
                .toList();
    }

    public record RestaurantSummary(UUID id, String name, double lat, double lng) {
    }

    private static OrderSummary mapSummary(Object[] row) {
        return new OrderSummary(
                (UUID) row[0],
                (UUID) row[1],
                (UUID) row[2],
                (String) row[3],
                (UUID) row[4],
                OrderStatus.valueOf((String) row[5]),
                PaymentStatus.valueOf((String) row[6]),
                ((Number) row[7]).longValue(),
                ((Number) row[8]).doubleValue(),
                ((Number) row[9]).doubleValue(),
                toInstant(row[10]),
                toInstant(row[11])
        );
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
