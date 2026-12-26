package com.tomato.order;

import com.tomato.auth.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderQueryRepository queryRepository;

    public OrderController(OrderService orderService, OrderQueryRepository queryRepository) {
        this.orderService = orderService;
        this.queryRepository = queryRepository;
    }

    @GetMapping
    public List<OrderSummary> listOrders(@AuthenticationPrincipal AuthPrincipal actor) {
        return queryRepository.findForActor(actor);
    }

    public record CreateOrderRequest(
            @NotNull UUID restaurantId,
            @Positive long total,
            @DecimalMin("-90.0") @DecimalMax("90.0") double dropLat,
            @DecimalMin("-180.0") @DecimalMax("180.0") double dropLng
    ) {
    }

    public record TransitionOrderRequest(@NotNull OrderStatus status) {
    }

    @PostMapping
    public ResponseEntity<OrderRecord> createOrder(
            @AuthenticationPrincipal AuthPrincipal actor,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        var result = orderService.createOrder(
                actor,
                idempotencyKey,
                new OrderService.CreateOrderCommand(
                        request.restaurantId(),
                        request.total(),
                        request.dropLat(),
                        request.dropLng()
                )
        );
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.order());
    }

    @GetMapping("/{id}")
    public OrderRecord getOrder(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable UUID id) {
        return orderService.getOrder(actor, id);
    }

    @PostMapping({"/{id}/status", "/{id}/transition"})
    public OrderRecord transitionOrder(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable UUID id,
            @Valid @RequestBody TransitionOrderRequest request) {
        return orderService.transition(actor, id, request.status());
    }
}
