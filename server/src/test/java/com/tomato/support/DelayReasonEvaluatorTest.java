package com.tomato.support;

import com.tomato.order.OrderEventRecord;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.PaymentStatus;
import com.tomato.tracking.EtaCalculator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DelayReasonEvaluatorTest {

    private final DefaultDelayReasonRules rulesConfig = new DefaultDelayReasonRules();
    private final DelayReasonEvaluator evaluator = new DelayReasonEvaluator(List.of(
            rulesConfig.paymentPendingRule(),
            rulesConfig.slowAcceptRule(),
            rulesConfig.slowKitchenRule(),
            rulesConfig.offerTimeoutsRule(),
            rulesConfig.noRiderRule(),
            rulesConfig.slowPickupRule(),
            rulesConfig.slowDeliveryRule()
    ));

    private OrderRecord order(OrderStatus status, PaymentStatus paymentStatus, UUID riderId, Instant createdAt) {
        return new OrderRecord(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), riderId,
                status, paymentStatus, 25000L, 12.97, 77.59,
                1, createdAt, createdAt
        );
    }

    private OrderEventRecord event(UUID orderId, String type, Instant at) {
        return new OrderEventRecord(UUID.randomUUID(), orderId, type, "{}", at);
    }

    @Test
    void detectsPaymentPending() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        OrderSupportContext ctx = new OrderSupportContext(
                order(OrderStatus.PLACED, PaymentStatus.PENDING, null, now),
                List.of(), Optional.empty(), new EtaCalculator.EtaEstimate(20, 4.0), now
        );

        assertThat(evaluator.evaluate(ctx)).extracting(DetectedDelay::reason)
                .containsExactly(DelayReason.PAYMENT_PENDING);
    }

    @Test
    void detectsSlowAcceptAfterPaid() {
        Instant now = Instant.parse("2026-12-25T10:10:00Z");
        OrderRecord ord = order(OrderStatus.PLACED, PaymentStatus.PAID, null, now.minusSeconds(600));
        OrderSupportContext ctx = new OrderSupportContext(
                ord,
                List.of(event(ord.id(), "PAYMENT_RECEIVED", now.minusSeconds(420))),
                Optional.empty(), new EtaCalculator.EtaEstimate(20, 4.0), now
        );

        assertThat(evaluator.evaluate(ctx)).extracting(DetectedDelay::reason)
                .containsExactly(DelayReason.SLOW_ACCEPT);
    }

    @Test
    void detectsSlowKitchen() {
        Instant now = Instant.parse("2026-12-25T10:30:00Z");
        OrderRecord ord = order(OrderStatus.ACCEPTED, PaymentStatus.PAID, null, now.minusSeconds(1800));
        OrderSupportContext ctx = new OrderSupportContext(
                ord,
                List.of(event(ord.id(), "STATUS_ACCEPTED", now.minusSeconds(1500))),
                Optional.empty(), new EtaCalculator.EtaEstimate(15, 3.0), now
        );

        assertThat(evaluator.evaluate(ctx)).extracting(DetectedDelay::reason)
                .containsExactly(DelayReason.SLOW_KITCHEN);
    }

    @Test
    void detectsOfferTimeoutsAndNoRiderTogether() {
        Instant now = Instant.parse("2026-12-25T10:10:00Z");
        OrderRecord ord = order(OrderStatus.READY, PaymentStatus.PAID, null, now.minusSeconds(600));
        OrderSupportContext ctx = new OrderSupportContext(
                ord,
                List.of(
                        event(ord.id(), "STATUS_READY", now.minusSeconds(240)),
                        event(ord.id(), "OFFER_EXPIRED", now.minusSeconds(180)),
                        event(ord.id(), "OFFER_EXPIRED", now.minusSeconds(120))
                ),
                Optional.empty(), new EtaCalculator.EtaEstimate(15, 3.0), now
        );

        assertThat(evaluator.evaluate(ctx)).extracting(DetectedDelay::reason)
                .containsExactlyInAnyOrder(DelayReason.OFFER_TIMEOUTS, DelayReason.NO_RIDER);
    }

    @Test
    void detectsSlowPickupAndSlowDelivery() {
        Instant now = Instant.parse("2026-12-25T10:40:00Z");
        UUID riderId = UUID.randomUUID();
        OrderRecord ready = order(OrderStatus.READY, PaymentStatus.PAID, riderId, now.minusSeconds(1200));
        OrderSupportContext pickupCtx = new OrderSupportContext(
                ready,
                List.of(event(ready.id(), "OFFER_ACCEPTED", now.minusSeconds(900))),
                Optional.empty(), new EtaCalculator.EtaEstimate(10, 2.0), now
        );
        assertThat(evaluator.evaluate(pickupCtx)).extracting(DetectedDelay::reason)
                .containsExactly(DelayReason.SLOW_PICKUP);

        OrderRecord pickedUp = order(OrderStatus.PICKED_UP, PaymentStatus.PAID, riderId, now.minusSeconds(2400));
        OrderSupportContext deliveryCtx = new OrderSupportContext(
                pickedUp,
                List.of(event(pickedUp.id(), "STATUS_PICKED_UP", now.minusSeconds(2000))),
                Optional.empty(), new EtaCalculator.EtaEstimate(10, 2.0), now
        );
        assertThat(evaluator.evaluate(deliveryCtx)).extracting(DetectedDelay::reason)
                .containsExactly(DelayReason.SLOW_DELIVERY);
    }
}
