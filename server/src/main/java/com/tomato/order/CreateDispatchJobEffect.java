package com.tomato.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class CreateDispatchJobEffect implements OrderSideEffectHandler {

    private final JdbcClient jdbc;

    public CreateDispatchJobEffect(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public TransitionEffect supportedEffect() {
        return TransitionEffect.CREATE_DISPATCH_JOB;
    }

    @Override
    public void execute(OrderRecord order) {
        jdbc.sql("""
                        INSERT INTO dispatch_jobs (id, order_id, run_at, attempts)
                        VALUES (:id, :orderId, now(), 0)
                        ON CONFLICT (order_id) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("orderId", order.id())
                .update();
    }
}
