package com.tomato.support;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class DelayReasonEvaluator {

    private final List<DelayReasonRule> rules;

    public DelayReasonEvaluator(List<DelayReasonRule> rules) {
        this.rules = rules;
    }

    public List<DetectedDelay> evaluate(OrderSupportContext ctx) {
        return rules.stream()
                .map(rule -> rule.evaluate(ctx))
                .flatMap(Optional::stream)
                .toList();
    }
}
