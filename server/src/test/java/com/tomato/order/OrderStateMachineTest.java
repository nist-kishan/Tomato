package com.tomato.order;

import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderStateMachineTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID RESTAURANT_ID = UUID.randomUUID();
    private static final UUID RIDER_ID = UUID.randomUUID();
    private static final UUID OTHER_ID = UUID.randomUUID();

    private final OrderStateMachine machine = new OrderStateMachine();

    private static final Set<String> ALLOWED_PAIRS = Set.of(
            "PLACED->ACCEPTED",
            "ACCEPTED->READY",
            "READY->PICKED_UP",
            "PICKED_UP->DELIVERED",
            "PLACED->CANCELLED",
            "ACCEPTED->CANCELLED",
            "READY->CANCELLED"
    );

    private OrderRecord order(OrderStatus status, PaymentStatus paymentStatus, UUID riderId) {
        return new OrderRecord(
                UUID.randomUUID(),
                CUSTOMER_ID,
                RESTAURANT_ID,
                riderId,
                status,
                paymentStatus,
                25000L,
                12.97,
                77.59,
                0,
                Instant.now(),
                Instant.now()
        );
    }

    @Test
    void exhaustiveAll36PairsRespectAllowedSet() {
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                String pair = from + "->" + to;
                boolean expectedAllowed = ALLOWED_PAIRS.contains(pair);
                assertThat(machine.isTransitionAllowed(from, to))
                        .as("Pair %s", pair)
                        .isEqualTo(expectedAllowed);

                if (!expectedAllowed) {
                    OrderRecord ord = order(from, PaymentStatus.PAID, RIDER_ID);
                    assertThatThrownBy(() -> machine.validate(ord, to, Role.ADMIN, OTHER_ID))
                            .as("Expected 409 for disallowed pair %s", pair)
                            .isInstanceOf(ApiException.class)
                            .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
                }
            }
        }
    }

    @Test
    void acceptRequiresPaidStatus() {
        OrderRecord unpaid = order(OrderStatus.PLACED, PaymentStatus.PENDING, null);
        assertThatThrownBy(() -> machine.validate(unpaid, OrderStatus.ACCEPTED, Role.RESTAURANT, RESTAURANT_ID))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("PAYMENT_REQUIRED");
                });

        OrderRecord paid = order(OrderStatus.PLACED, PaymentStatus.PAID, null);
        assertThat(machine.validate(paid, OrderStatus.ACCEPTED, Role.RESTAURANT, RESTAURANT_ID))
                .isEqualTo(TransitionEffect.NONE);
    }

    @Test
    void readyCreatesDispatchJob() {
        OrderRecord accepted = order(OrderStatus.ACCEPTED, PaymentStatus.PAID, null);
        assertThat(machine.validate(accepted, OrderStatus.READY, Role.RESTAURANT, RESTAURANT_ID))
                .isEqualTo(TransitionEffect.CREATE_DISPATCH_JOB);
    }

    @Test
    void pickupAndDeliverRequireMatchingAssignedRider() {
        OrderRecord ready = order(OrderStatus.READY, PaymentStatus.PAID, RIDER_ID);
        assertThatThrownBy(() -> machine.validate(ready, OrderStatus.PICKED_UP, Role.RIDER, OTHER_ID))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        assertThat(machine.validate(ready, OrderStatus.PICKED_UP, Role.RIDER, RIDER_ID))
                .isEqualTo(TransitionEffect.NONE);

        OrderRecord pickedUp = order(OrderStatus.PICKED_UP, PaymentStatus.PAID, RIDER_ID);
        assertThat(machine.validate(pickedUp, OrderStatus.DELIVERED, Role.RIDER, RIDER_ID))
                .isEqualTo(TransitionEffect.RELEASE_RIDER_CAPACITY);
    }

    @ParameterizedTest
    @CsvSource({
            "PLACED,CUSTOMER,NONE",
            "PLACED,RESTAURANT,NONE",
            "PLACED,ADMIN,NONE",
            "ACCEPTED,RESTAURANT,EXPIRE_OFFERS_AND_RELEASE_CAPACITY",
            "ACCEPTED,ADMIN,EXPIRE_OFFERS_AND_RELEASE_CAPACITY",
            "READY,RESTAURANT,EXPIRE_OFFERS_AND_RELEASE_CAPACITY",
            "READY,ADMIN,EXPIRE_OFFERS_AND_RELEASE_CAPACITY"
    })
    void cancellationRulesAndEffects(OrderStatus from, Role role, TransitionEffect expectedEffect) {
        UUID actorId = switch (role) {
            case CUSTOMER -> CUSTOMER_ID;
            case RESTAURANT -> RESTAURANT_ID;
            default -> OTHER_ID;
        };
        OrderRecord ord = order(from, PaymentStatus.PAID, RIDER_ID);
        assertThat(machine.validate(ord, OrderStatus.CANCELLED, role, actorId)).isEqualTo(expectedEffect);
    }

    @Test
    void customerCannotCancelAfterAccepted() {
        OrderRecord accepted = order(OrderStatus.ACCEPTED, PaymentStatus.PAID, null);
        assertThatThrownBy(() -> machine.validate(accepted, OrderStatus.CANCELLED, Role.CUSTOMER, CUSTOMER_ID))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }
}
