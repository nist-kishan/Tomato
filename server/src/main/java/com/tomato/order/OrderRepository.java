package com.tomato.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class OrderRepository implements OrderReader, OrderWriter {

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<OrderRecord> findById(UUID orderId) {
        return jdbc.sql("""
                        SELECT id, customer_id, restaurant_id, rider_id, status, payment_status,
                               total, drop_lat, drop_lng, version, created_at, updated_at
                        FROM orders
                        WHERE id = :id
                        """)
                .param("id", orderId)
                .query(this::mapOrder)
                .optional();
    }

    @Override
    public Optional<OrderRecord> findByIdForUpdate(UUID orderId) {
        return jdbc.sql("""
                        SELECT id, customer_id, restaurant_id, rider_id, status, payment_status,
                               total, drop_lat, drop_lng, version, created_at, updated_at
                        FROM orders
                        WHERE id = :id
                        FOR UPDATE
                        """)
                .param("id", orderId)
                .query(this::mapOrder)
                .optional();
    }

    @Override
    public List<OrderEventRecord> findEvents(UUID orderId) {
        return jdbc.sql("""
                        SELECT id, order_id, type, detail::text AS detail_json, created_at
                        FROM order_events
                        WHERE order_id = :orderId
                        ORDER BY created_at ASC
                        """)
                .param("orderId", orderId)
                .query((rs, rowNum) -> new OrderEventRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("order_id", UUID.class),
                        rs.getString("type"),
                        rs.getString("detail_json"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .list();
    }

    @Override
    public boolean restaurantExists(UUID restaurantId) {
        Integer count = jdbc.sql("SELECT COUNT(*) FROM restaurants WHERE user_id = :id")
                .param("id", restaurantId)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    @Override
    public void insertOrder(OrderRecord order) {
        jdbc.sql("""
                        INSERT INTO orders (id, customer_id, restaurant_id, rider_id, status, payment_status,
                                            total, drop_lat, drop_lng, version)
                        VALUES (:id, :customerId, :restaurantId, :riderId, :status, :paymentStatus,
                                :total, :dropLat, :dropLng, :version)
                        """)
                .param("id", order.id())
                .param("customerId", order.customerId())
                .param("restaurantId", order.restaurantId())
                .param("riderId", order.riderId())
                .param("status", order.status().name())
                .param("paymentStatus", order.paymentStatus().name())
                .param("total", order.total())
                .param("dropLat", order.dropLat())
                .param("dropLng", order.dropLng())
                .param("version", order.version())
                .update();
    }

    @Override
    public int updateStatus(UUID orderId, OrderStatus expectedFrom, OrderStatus targetTo) {
        return jdbc.sql("""
                        UPDATE orders
                        SET status = :targetTo,
                            version = version + 1,
                            updated_at = now()
                        WHERE id = :orderId AND status = :expectedFrom
                        """)
                .param("orderId", orderId)
                .param("expectedFrom", expectedFrom.name())
                .param("targetTo", targetTo.name())
                .update();
    }

    @Override
    public int markPaid(UUID orderId) {
        return jdbc.sql("""
                        UPDATE orders
                        SET payment_status = 'PAID',
                            version = version + 1,
                            updated_at = now()
                        WHERE id = :orderId AND payment_status <> 'PAID'
                        """)
                .param("orderId", orderId)
                .update();
    }

    @Override
    public void insertEvent(UUID orderId, String type, String detailJson) {
        jdbc.sql("""
                        INSERT INTO order_events (id, order_id, type, detail)
                        VALUES (:id, :orderId, :type, CAST(:detail AS jsonb))
                        """)
                .param("id", UUID.randomUUID())
                .param("orderId", orderId)
                .param("type", type)
                .param("detail", detailJson)
                .update();
    }

    private OrderRecord mapOrder(ResultSet rs, int rowNum) throws SQLException {
        return new OrderRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getObject("restaurant_id", UUID.class),
                rs.getObject("rider_id", UUID.class),
                OrderStatus.valueOf(rs.getString("status")),
                PaymentStatus.valueOf(rs.getString("payment_status")),
                rs.getLong("total"),
                rs.getDouble("drop_lat"),
                rs.getDouble("drop_lng"),
                rs.getInt("version"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant()
        );
    }
}
