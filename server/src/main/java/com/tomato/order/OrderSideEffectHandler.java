package com.tomato.order;

public interface OrderSideEffectHandler {
    TransitionEffect supportedEffect();

    void execute(OrderRecord order);
}
