package com.tomato.support;

import com.tomato.order.OrderStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Deterministic template responder built from verified read-only order data.
 * Used directly when no LLM API key is configured or as automatic fallback.
 */
@Component
public class TemplateSupportResponder implements SupportResponder {

    @Override
    public String respond(OrderSupportContext ctx, List<DetectedDelay> delays, String question) {
        StringBuilder sb = new StringBuilder();
        OrderStatus status = ctx.order().status();
        sb.append("Your order ").append(ctx.order().id())
                .append(" is currently ").append(status)
                .append(" (payment: ").append(ctx.order().paymentStatus()).append(").");

        if (status != OrderStatus.DELIVERED && status != OrderStatus.CANCELLED) {
            sb.append(" Estimated ETA: ").append(ctx.eta().minutes())
                    .append(" min (").append(ctx.eta().remainingDistanceKm()).append(" km remaining).");
        }

        if (ctx.riderLocation().isPresent()) {
            var loc = ctx.riderLocation().get();
            sb.append(" Rider last seen at (")
                    .append(loc.lat()).append(", ").append(loc.lng()).append(").");
        }

        if (delays.isEmpty()) {
            sb.append(" No delays detected.");
        } else {
            String details = delays.stream()
                    .map(d -> d.reason() + ": " + d.detail())
                    .collect(Collectors.joining(" "));
            sb.append(" Delay summary — ").append(details);
        }

        return sb.toString();
    }
}
