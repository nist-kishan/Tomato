package com.tomato.order;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {

    private final OrderReader reader = mock(OrderReader.class);
    private final OrderWriter writer = mock(OrderWriter.class);
    private final IdempotencyStore idempotencyStore = mock(IdempotencyStore.class);
    private final RequestHasher hasher = new Sha256RequestHasher();
    private final OrderStateMachine stateMachine = new OrderStateMachine();
    private final OrderSideEffectHandler dispatchEffect = mock(OrderSideEffectHandler.class);

    private OrderService service() {
        when(dispatchEffect.supportedEffect()).thenReturn(TransitionEffect.CREATE_DISPATCH_JOB);
        return new OrderService(reader, writer, idempotencyStore, hasher, stateMachine, List.of(dispatchEffect));
    }

    @Test
    void createOrderWithSameIdempotencyKeyAndPayloadReplaysExistingOrder() {
        UUID customerId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        AuthPrincipal customer = new AuthPrincipal(customerId, "c@tomato.dev", Role.CUSTOMER);
        var cmd = new OrderService.CreateOrderCommand(restaurantId, 15000L, 12.9, 77.6);
        String hash = hasher.sha256Hex(cmd.canonical());
        OrderRecord existing = new OrderRecord(
                orderId, customerId, restaurantId, null,
                OrderStatus.PLACED, PaymentStatus.PENDING, 15000L, 12.9, 77.6,
                0, Instant.now(), Instant.now()
        );

        when(idempotencyStore.find(customerId, "key-1"))
                .thenReturn(Optional.of(new IdempotencyStore.Entry(customerId, "key-1", hash, orderId)));
        when(reader.findById(orderId)).thenReturn(Optional.of(existing));

        var result = service().createOrder(customer, "key-1", cmd);

        assertThat(result.replayed()).isTrue();
        assertThat(result.order().id()).isEqualTo(orderId);
        verify(writer, never()).insertOrder(any());
    }

    @Test
    void createOrderWithSameIdempotencyKeyAndDifferentPayloadReturns409() {
        UUID customerId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        AuthPrincipal customer = new AuthPrincipal(customerId, "c@tomato.dev", Role.CUSTOMER);
        var cmd = new OrderService.CreateOrderCommand(restaurantId, 99999L, 12.9, 77.6);

        when(idempotencyStore.find(customerId, "key-1"))
                .thenReturn(Optional.of(new IdempotencyStore.Entry(customerId, "key-1", "different-hash", UUID.randomUUID())));

        assertThatThrownBy(() -> service().createOrder(customer, "key-1", cmd))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
                });
    }

    @Test
    void transitionAcceptedToReadyExecutesDispatchSideEffect() {
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        AuthPrincipal restaurant = new AuthPrincipal(restaurantId, "r@tomato.dev", Role.RESTAURANT);
        OrderRecord accepted = new OrderRecord(
                orderId, UUID.randomUUID(), restaurantId, null,
                OrderStatus.ACCEPTED, PaymentStatus.PAID, 15000L, 12.9, 77.6,
                1, Instant.now(), Instant.now()
        );
        OrderRecord ready = new OrderRecord(
                orderId, accepted.customerId(), restaurantId, null,
                OrderStatus.READY, PaymentStatus.PAID, 15000L, 12.9, 77.6,
                2, accepted.createdAt(), Instant.now()
        );

        when(reader.findByIdForUpdate(orderId)).thenReturn(Optional.of(accepted));
        when(writer.updateStatus(orderId, OrderStatus.ACCEPTED, OrderStatus.READY)).thenReturn(1);
        when(reader.findById(orderId)).thenReturn(Optional.of(ready));

        OrderRecord result = service().transition(restaurant, orderId, OrderStatus.READY);

        assertThat(result.status()).isEqualTo(OrderStatus.READY);
        verify(dispatchEffect).execute(eq(accepted));
    }
}
