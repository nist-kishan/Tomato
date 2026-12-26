package com.tomato.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class IdempotencyRepository implements IdempotencyStore {

    private final JdbcClient jdbc;

    public IdempotencyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Entry> find(UUID customerId, String key) {
        return jdbc.sql("""
                        SELECT customer_id, key, request_hash, order_id
                        FROM idempotency_keys
                        WHERE customer_id = :customerId AND key = :key
                        """)
                .param("customerId", customerId)
                .param("key", key)
                .query((rs, rowNum) -> new Entry(
                        rs.getObject("customer_id", UUID.class),
                        rs.getString("key"),
                        rs.getString("request_hash"),
                        rs.getObject("order_id", UUID.class)
                ))
                .optional();
    }

    @Override
    public void save(UUID customerId, String key, String requestHash, UUID orderId) {
        jdbc.sql("""
                        INSERT INTO idempotency_keys (id, customer_id, key, request_hash, order_id)
                        VALUES (:id, :customerId, :key, :requestHash, :orderId)
                        """)
                .param("id", UUID.randomUUID())
                .param("customerId", customerId)
                .param("key", key)
                .param("requestHash", requestHash)
                .param("orderId", orderId)
                .update();
    }
}
