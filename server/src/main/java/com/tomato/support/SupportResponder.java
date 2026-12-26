package com.tomato.support;

import java.util.List;

public interface SupportResponder {
    String respond(OrderSupportContext ctx, List<DetectedDelay> delays, String question);
}
