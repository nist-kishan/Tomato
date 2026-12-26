package com.tomato.order;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

@Component
public class ReleaseRiderCapacityEffect implements OrderSideEffectHandler {

    private final EntityManager em;

    public ReleaseRiderCapacityEffect(EntityManager em) {
        this.em = em;
    }

    @Override
    public TransitionEffect supportedEffect() {
        return TransitionEffect.RELEASE_RIDER_CAPACITY;
    }

    @Override
    public void execute(OrderRecord order) {
        if (order.riderId() == null) {
            return;
        }
        em.createNativeQuery("""
                        UPDATE riders
                        SET load = load - 1
                        WHERE user_id = :riderId AND load > 0
                        """)
                .setParameter("riderId", order.riderId())
                .executeUpdate();
    }
}
