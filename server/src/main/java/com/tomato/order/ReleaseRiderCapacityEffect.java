package com.tomato.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class ReleaseRiderCapacityEffect implements OrderSideEffectHandler {

    private final JdbcClient jdbc;

    public ReleaseRiderCapacityEffect(JdbcClient jdbc) {
        this.jdbc = jdbc;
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
        jdbc.sql("""
                        UPDATE riders
                        SET load = load - 1
                        WHERE user_id = :riderId AND load > 0
                        """)
                .param("riderId", order.riderId())
                .update();
    }
}
