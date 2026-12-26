package com.tomato.payment;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class PaymentEventRepository implements PaymentEventStore {

    private final EntityManager em;

    public PaymentEventRepository(EntityManager em) {
        this.em = em;
    }

    @Override
    public boolean tryInsert(String eventId, UUID orderId, long amount) {
        int rows = em.createNativeQuery("""
                        INSERT INTO payment_events (event_id, order_id, amount)
                        VALUES (:eventId, :orderId, :amount)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .setParameter("eventId", eventId)
                .setParameter("orderId", orderId)
                .setParameter("amount", amount)
                .executeUpdate();
        return rows == 1;
    }
}
