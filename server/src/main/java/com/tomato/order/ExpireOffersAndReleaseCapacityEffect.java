package com.tomato.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Expires pending offers for a cancelled order and releases reserved rider slots
 * in the same transaction. Always updates offers before riders to preserve lock order.
 */
@Component
public class ExpireOffersAndReleaseCapacityEffect implements OrderSideEffectHandler {

    private final JdbcClient jdbc;

    public ExpireOffersAndReleaseCapacityEffect(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public TransitionEffect supportedEffect() {
        return TransitionEffect.EXPIRE_OFFERS_AND_RELEASE_CAPACITY;
    }

    @Override
    public void execute(OrderRecord order) {
        List<UUID> expiredOfferRiders = jdbc.sql("""
                        UPDATE offers
                        SET status = 'EXPIRED'
                        WHERE order_id = :orderId AND status = 'PENDING'
                        RETURNING rider_id
                        """)
                .param("orderId", order.id())
                .query((rs, rowNum) -> rs.getObject("rider_id", UUID.class))
                .list();

        for (UUID riderId : expiredOfferRiders) {
            decrementRiderLoad(riderId);
        }

        if (order.riderId() != null) {
            decrementRiderLoad(order.riderId());
        }

        // Remove any queued dispatch job so cancelled orders never leave orphan jobs.
        jdbc.sql("DELETE FROM dispatch_jobs WHERE order_id = :orderId")
                .param("orderId", order.id())
                .update();
    }

    private void decrementRiderLoad(UUID riderId) {
        jdbc.sql("""
                        UPDATE riders
                        SET load = load - 1
                        WHERE user_id = :riderId AND load > 0
                        """)
                .param("riderId", riderId)
                .update();
    }
}
