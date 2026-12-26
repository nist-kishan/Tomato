package com.tomato.support;

import java.util.Optional;

public interface DelayReasonRule {
    Optional<DetectedDelay> evaluate(OrderSupportContext ctx);
}
