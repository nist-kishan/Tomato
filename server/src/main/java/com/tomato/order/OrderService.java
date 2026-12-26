package com.tomato.order;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderReader orderReader;
    private final OrderWriter orderWriter;
    private final IdempotencyStore idempotencyStore;
    private final RequestHasher requestHasher;
    private final OrderStateMachine stateMachine;
    private final Map<TransitionEffect, OrderSideEffectHandler> effectHandlers = new EnumMap<>(TransitionEffect.class);

    public OrderService(
            OrderReader orderReader,
            OrderWriter orderWriter,
            IdempotencyStore idempotencyStore,
            RequestHasher requestHasher,
            OrderStateMachine stateMachine,
            List<OrderSideEffectHandler> handlers) {
        this.orderReader = orderReader;
        this.orderWriter = orderWriter;
        this.idempotencyStore = idempotencyStore;
        this.requestHasher = requestHasher;
        this.stateMachine = stateMachine;
        for (OrderSideEffectHandler handler : handlers) {
            this.effectHandlers.put(handler.supportedEffect(), handler);
        }
    }

    public record CreateOrderCommand(UUID restaurantId, long total, double dropLat, double dropLng) {
        String canonical() {
            return restaurantId + "|" + total + "|" + dropLat + "|" + dropLng;
        }
    }

    public record CreateOrderResult(OrderRecord order, boolean replayed) {
    }

    @Transactional
    public CreateOrderResult createOrder(AuthPrincipal actor, String idempotencyKey, CreateOrderCommand command) {
        if (actor.role() != Role.CUSTOMER) {
            throw ApiException.forbidden("CUSTOMER_REQUIRED", "Only customers can create orders");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required");
        }

        String key = idempotencyKey.trim();
        String requestHash = requestHasher.sha256Hex(command.canonical());

        var existing = idempotencyStore.find(actor.userId(), key);
        if (existing.isPresent()) {
            IdempotencyStore.Entry entry = existing.get();
            if (!entry.requestHash().equals(requestHash)) {
                throw ApiException.conflict(
                        "IDEMPOTENCY_KEY_REUSED",
                        "Idempotency-Key was already used with a different request payload"
                );
            }
            OrderRecord existingOrder = orderReader.findById(entry.orderId())
                    .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));
            return new CreateOrderResult(existingOrder, true);
        }

        if (!orderReader.restaurantExists(command.restaurantId())) {
            throw ApiException.notFound("RESTAURANT_NOT_FOUND", "Restaurant not found");
        }

        Instant now = Instant.now();
        OrderRecord order = new OrderRecord(
                UUID.randomUUID(),
                actor.userId(),
                command.restaurantId(),
                null,
                OrderStatus.PLACED,
                PaymentStatus.PENDING,
                command.total(),
                command.dropLat(),
                command.dropLng(),
                0,
                now,
                now
        );

        orderWriter.insertOrder(order);
        idempotencyStore.save(actor.userId(), key, requestHash, order.id());
        orderWriter.insertEvent(order.id(), "ORDER_PLACED",
                "{\"total\":" + order.total() + ",\"actorId\":\"" + actor.userId() + "\"}");

        return new CreateOrderResult(order, false);
    }

    public OrderRecord getOrder(AuthPrincipal actor, UUID orderId) {
        OrderRecord order = orderReader.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));
        enforceReadAccess(actor, order);
        return order;
    }

    @Transactional
    public OrderRecord transition(AuthPrincipal actor, UUID orderId, OrderStatus targetStatus) {
        OrderRecord order = orderReader.findByIdForUpdate(orderId)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));

        TransitionEffect effect = stateMachine.validate(order, targetStatus, actor.role(), actor.userId());

        int updated = orderWriter.updateStatus(order.id(), order.status(), targetStatus);
        if (updated == 0) {
            throw ApiException.conflict("CONCURRENT_MODIFICATION", "Order status changed concurrently");
        }

        OrderSideEffectHandler handler = effectHandlers.get(effect);
        if (handler != null) {
            handler.execute(order);
        }

        orderWriter.insertEvent(order.id(), "STATUS_" + targetStatus.name(),
                "{\"from\":\"" + order.status() + "\",\"to\":\"" + targetStatus + "\",\"actorId\":\"" + actor.userId() + "\"}");

        return orderReader.findById(order.id())
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));
    }

    private void enforceReadAccess(AuthPrincipal actor, OrderRecord order) {
        boolean allowed = switch (actor.role()) {
            case ADMIN -> true;
            case CUSTOMER -> order.customerId().equals(actor.userId());
            case RESTAURANT -> order.restaurantId().equals(actor.userId());
            case RIDER -> actor.userId().equals(order.riderId());
        };
        if (!allowed) {
            throw ApiException.forbidden("ORDER_ACCESS_DENIED", "You do not have access to this order");
        }
    }
}
