package com.tomato.order;

import com.tomato.auth.AuthPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Role-scoped read queries against PostgreSQL orders joined with restaurants.
 * Every query derives scope strictly from the authenticated principal.
 */
@Repository
public class OrderQueryRepository {

    private final JdbcClient jdbc;

    public OrderQueryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<OrderSummary> findForActor(AuthPrincipal actor) {
        String baseSelect = """
                SELECT o.id, o.customer_id, o.restaurant_id, r.name AS restaurant_name,
                       o.rider_id, o.status, o.payment_status, o.total,
                       o.drop_lat, o.drop_lng, o.created_at, o.updated_at
                FROM orders o
                JOIN restaurants r ON r.user_id = o.restaurant_id
                """;

        return switch (actor.role()) {
            case ADMIN -> jdbc.sql(baseSelect + " ORDER BY o.created_at DESC LIMIT 100")
                    .query(this::mapSummary)
                    .list();
            case CUSTOMER -> jdbc.sql(baseSelect + " WHERE o.customer_id = :userId ORDER BY o.created_at DESC LIMIT 100")
                    .param("userId", actor.userId())
                    .query(this::mapSummary)
                    .list();
            case RESTAURANT -> jdbc.sql(baseSelect + " WHERE o.restaurant_id = :userId ORDER BY o.created_at DESC LIMIT 100")
                    .param("userId", actor.userId())
                    .query(this::mapSummary)
                    .list();
            case RIDER -> jdbc.sql(baseSelect + " WHERE o.rider_id = :userId ORDER BY o.created_at DESC LIMIT 100")
                    .param("userId", actor.userId())
                    .query(this::mapSummary)
                    .list();
        };
    }

    public List<RestaurantSummary> findAllRestaurants() {
        return jdbc.sql("""
                        SELECT user_id, name, lat, lng
                        FROM restaurants
                        ORDER BY name ASC
                        LIMIT 200
                        """)
                .query((rs, rowNum) -> new RestaurantSummary(
                        rs.getObject("user_id", UUID.class),
                        rs.getString("name"),
                        rs.getDouble("lat"),
                        rs.getDouble("lng")
                ))
                .list();
    }

    public record RestaurantSummary(UUID id, String name, double lat, double lng) {
    }

    private OrderSummary mapSummary(ResultSet rs, int rowNum) throws SQLException {
        return new OrderSummary(
                rs.getObject("id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getObject("restaurant_id", UUID.class),
                rs.getString("restaurant_name"),
                rs.getObject("rider_id", UUID.class),
                OrderStatus.valueOf(rs.getString("status")),
                PaymentStatus.valueOf(rs.getString("payment_status")),
                rs.getLong("total"),
                rs.getDouble("drop_lat"),
                rs.getDouble("drop_lng"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant()
        );
    }
}
