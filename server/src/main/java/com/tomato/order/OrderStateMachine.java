package com.tomato.order;

import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Single source of truth for allowed order status transitions, actor checks,
 * payment/assignment guards, and resulting side effects.
 */
@Component
public class OrderStateMachine {

    private record TransitionKey(OrderStatus from, OrderStatus to) {
    }

    private record TransitionRule(
            Set<Role> allowedRoles,
            boolean requirePaid,
            boolean requireAssignedRider,
            TransitionEffect effect
    ) {
    }

    private static final Map<TransitionKey, TransitionRule> RULES = Map.of(
            new TransitionKey(OrderStatus.PLACED, OrderStatus.ACCEPTED),
            new TransitionRule(Set.of(Role.RESTAURANT), true, false, TransitionEffect.NONE),

            new TransitionKey(OrderStatus.ACCEPTED, OrderStatus.READY),
            new TransitionRule(Set.of(Role.RESTAURANT), false, false, TransitionEffect.CREATE_DISPATCH_JOB),

            new TransitionKey(OrderStatus.READY, OrderStatus.PICKED_UP),
            new TransitionRule(Set.of(Role.RIDER), false, true, TransitionEffect.NONE),

            new TransitionKey(OrderStatus.PICKED_UP, OrderStatus.DELIVERED),
            new TransitionRule(Set.of(Role.RIDER), false, true, TransitionEffect.RELEASE_RIDER_CAPACITY),

            new TransitionKey(OrderStatus.PLACED, OrderStatus.CANCELLED),
            new TransitionRule(Set.of(Role.CUSTOMER, Role.RESTAURANT, Role.ADMIN), false, false, TransitionEffect.NONE),

            new TransitionKey(OrderStatus.ACCEPTED, OrderStatus.CANCELLED),
            new TransitionRule(Set.of(Role.RESTAURANT, Role.ADMIN), false, false, TransitionEffect.EXPIRE_OFFERS_AND_RELEASE_CAPACITY),

            new TransitionKey(OrderStatus.READY, OrderStatus.CANCELLED),
            new TransitionRule(Set.of(Role.RESTAURANT, Role.ADMIN), false, false, TransitionEffect.EXPIRE_OFFERS_AND_RELEASE_CAPACITY)
    );

    public TransitionEffect validate(OrderRecord order, OrderStatus targetStatus, Role actorRole, UUID actorId) {
        TransitionRule rule = RULES.get(new TransitionKey(order.status(), targetStatus));
        if (rule == null) {
            throw ApiException.conflict(
                    "INVALID_TRANSITION",
                    "Transition from " + order.status() + " to " + targetStatus + " is not allowed"
            );
        }

        if (!rule.allowedRoles().contains(actorRole)) {
            throw ApiException.forbidden(
                    "ROLE_NOT_ALLOWED",
                    "Role " + actorRole + " cannot transition order from " + order.status() + " to " + targetStatus
            );
        }

        if (actorRole == Role.CUSTOMER && !order.customerId().equals(actorId)) {
            throw ApiException.forbidden("ORDER_ACCESS_DENIED", "You do not own this order");
        }
        if (actorRole == Role.RESTAURANT && !order.restaurantId().equals(actorId)) {
            throw ApiException.forbidden("ORDER_ACCESS_DENIED", "This order belongs to another restaurant");
        }
        if (rule.requireAssignedRider()) {
            if (order.riderId() == null || !order.riderId().equals(actorId)) {
                throw ApiException.conflict(
                        "RIDER_MISMATCH",
                        "Only the assigned rider can transition this order to " + targetStatus
                );
            }
        }
        if (rule.requirePaid() && order.paymentStatus() != PaymentStatus.PAID) {
            throw ApiException.conflict(
                    "PAYMENT_REQUIRED",
                    "Order must be PAID before transitioning to " + targetStatus
            );
        }

        return rule.effect();
    }

    public boolean isTransitionAllowed(OrderStatus from, OrderStatus to) {
        return RULES.containsKey(new TransitionKey(from, to));
    }
}
