package com.tomato.payment;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class PaymentEventRepository implements PaymentEventStore {

    private final JdbcClient jdbc;

    public PaymentEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean tryInsert(String eventId, UUID orderId, long amount) {
        int rows = jdbc.sql("""
                        INSERT INTO payment_events (event_id, order_id, amount)
                        VALUES (:eventId, :orderId, :amount)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .param("eventId", eventId)
                .param("orderId", orderId)
                .param("amount", amount)
                .update();
        return rows == 1;
    }
}
