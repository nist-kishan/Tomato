package com.tomato.support;

import com.tomato.order.OrderStatus;
import com.tomato.order.PaymentStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Default rule-based delay detectors (OCP: add new DelayReasonRule beans to extend).
 */
@Configuration
public class DefaultDelayReasonRules {

    @Bean
    DelayReasonRule paymentPendingRule() {
        return ctx -> {
            if (ctx.order().status() == OrderStatus.PLACED
                    && ctx.order().paymentStatus() == PaymentStatus.PENDING) {
                return Optional.of(new DetectedDelay(
                        DelayReason.PAYMENT_PENDING,
                        "Payment has not been confirmed yet."
                ));
            }
            return Optional.empty();
        };
    }

    @Bean
    DelayReasonRule slowAcceptRule() {
        return ctx -> {
            if (ctx.order().status() == OrderStatus.PLACED
                    && ctx.order().paymentStatus() == PaymentStatus.PAID) {
                Instant paidAt = ctx.firstEventTime("PAYMENT_RECEIVED").orElse(ctx.order().createdAt());
                long minutes = Duration.between(paidAt, ctx.now()).toMinutes();
                if (minutes >= 5) {
                    return Optional.of(new DetectedDelay(
                            DelayReason.SLOW_ACCEPT,
                            "Waiting " + minutes + " minutes for the restaurant to accept the paid order."
                    ));
                }
            }
            return Optional.empty();
        };
    }

    @Bean
    DelayReasonRule slowKitchenRule() {
        return ctx -> {
            if (ctx.order().status() == OrderStatus.ACCEPTED) {
                Instant acceptedAt = ctx.firstEventTime("STATUS_ACCEPTED").orElse(ctx.order().updatedAt());
                long minutes = Duration.between(acceptedAt, ctx.now()).toMinutes();
                if (minutes >= 20) {
                    return Optional.of(new DetectedDelay(
                            DelayReason.SLOW_KITCHEN,
                            "The restaurant has been preparing the order for " + minutes + " minutes."
                    ));
                }
            }
            return Optional.empty();
        };
    }

    @Bean
    DelayReasonRule offerTimeoutsRule() {
        return ctx -> {
            long timeouts = ctx.countEvents("OFFER_EXPIRED");
            if (timeouts >= 2 && ctx.order().riderId() == null) {
                return Optional.of(new DetectedDelay(
                        DelayReason.OFFER_TIMEOUTS,
                        timeouts + " rider offers timed out while finding a courier."
                ));
            }
            return Optional.empty();
        };
    }

    @Bean
    DelayReasonRule noRiderRule() {
        return ctx -> {
            if (ctx.order().status() == OrderStatus.READY && ctx.order().riderId() == null) {
                Instant readyAt = ctx.firstEventTime("STATUS_READY").orElse(ctx.order().updatedAt());
                long minutes = Duration.between(readyAt, ctx.now()).toMinutes();
                if (minutes >= 3) {
                    return Optional.of(new DetectedDelay(
                            DelayReason.NO_RIDER,
                            "No rider has accepted the order yet (" + minutes + " minutes since ready)."
                    ));
                }
            }
            return Optional.empty();
        };
    }

    @Bean
    DelayReasonRule slowPickupRule() {
        return ctx -> {
            if (ctx.order().status() == OrderStatus.READY && ctx.order().riderId() != null) {
                Instant assignedAt = ctx.firstEventTime("OFFER_ACCEPTED").orElse(ctx.order().updatedAt());
                long minutes = Duration.between(assignedAt, ctx.now()).toMinutes();
                if (minutes >= 12) {
                    return Optional.of(new DetectedDelay(
                            DelayReason.SLOW_PICKUP,
                            "Rider was assigned " + minutes + " minutes ago and has not picked up the order yet."
                    ));
                }
            }
            return Optional.empty();
        };
    }

    @Bean
    DelayReasonRule slowDeliveryRule() {
        return ctx -> {
            if (ctx.order().status() == OrderStatus.PICKED_UP) {
                Instant pickedUpAt = ctx.firstEventTime("STATUS_PICKED_UP").orElse(ctx.order().updatedAt());
                long minutes = Duration.between(pickedUpAt, ctx.now()).toMinutes();
                if (minutes >= 30) {
                    return Optional.of(new DetectedDelay(
                            DelayReason.SLOW_DELIVERY,
                            "Order has been in transit for " + minutes + " minutes."
                    ));
                }
            }
            return Optional.empty();
        };
    }
}
