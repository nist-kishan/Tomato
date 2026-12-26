package com.tomato.order;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Expires pending offers for a cancelled order and releases reserved rider slots
 * in the same transaction. Always updates offers before riders to preserve lock order.
 */
@Component
public class ExpireOffersAndReleaseCapacityEffect implements OrderSideEffectHandler {

    private final EntityManager em;

    public ExpireOffersAndReleaseCapacityEffect(EntityManager em) {
        this.em = em;
    }

    @Override
    public TransitionEffect supportedEffect() {
        return TransitionEffect.EXPIRE_OFFERS_AND_RELEASE_CAPACITY;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void execute(OrderRecord order) {
        List<UUID> expiredOfferRiders = em.createNativeQuery("""
                        UPDATE offers
                        SET status = 'EXPIRED'
                        WHERE order_id = :orderId AND status = 'PENDING'
                        RETURNING rider_id
                        """)
                .setParameter("orderId", order.id())
                .getResultList();

        for (UUID riderId : expiredOfferRiders) {
            decrementRiderLoad(riderId);
        }

        if (order.riderId() != null) {
            decrementRiderLoad(order.riderId());
        }

        // Remove any queued dispatch job so cancelled orders never leave orphan jobs.
        em.createNativeQuery("DELETE FROM dispatch_jobs WHERE order_id = :orderId")
                .setParameter("orderId", order.id())
                .executeUpdate();
    }

    private void decrementRiderLoad(UUID riderId) {
        em.createNativeQuery("""
                        UPDATE riders
                        SET load = load - 1
                        WHERE user_id = :riderId AND load > 0
                        """)
                .setParameter("riderId", riderId)
                .executeUpdate();
    }
}
