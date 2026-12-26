package com.tomato.order;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class CreateDispatchJobEffect implements OrderSideEffectHandler {

    private final EntityManager em;

    public CreateDispatchJobEffect(EntityManager em) {
        this.em = em;
    }

    @Override
    public TransitionEffect supportedEffect() {
        return TransitionEffect.CREATE_DISPATCH_JOB;
    }

    @Override
    public void execute(OrderRecord order) {
        em.createNativeQuery("""
                        INSERT INTO dispatch_jobs (id, order_id, run_at, attempts)
                        VALUES (:id, :orderId, now(), 0)
                        ON CONFLICT (order_id) DO NOTHING
                        """)
                .setParameter("id", UUID.randomUUID())
                .setParameter("orderId", order.id())
                .executeUpdate();
    }
}
