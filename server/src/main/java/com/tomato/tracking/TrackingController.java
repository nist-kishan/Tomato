package com.tomato.tracking;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private static final long STREAM_TIMEOUT_MS = 30 * 60 * 1000L;

    private final OrderReader orderReader;
    private final TrackingSnapshotService snapshotService;
    private final SseHub sseHub;

    public TrackingController(OrderReader orderReader, TrackingSnapshotService snapshotService, SseHub sseHub) {
        this.orderReader = orderReader;
        this.snapshotService = snapshotService;
        this.sseHub = sseHub;
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter trackOrder(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable UUID id) {
        OrderRecord order = orderReader.findById(id)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));

        boolean allowed = actor.role() == Role.ADMIN
                || (actor.role() == Role.CUSTOMER && order.customerId().equals(actor.userId()));
        if (!allowed) {
            throw ApiException.forbidden("TRACKING_ACCESS_DENIED", "Only the order's customer or admin can subscribe");
        }

        SseEmitter emitter = sseHub.subscribe(id, STREAM_TIMEOUT_MS);
        snapshotService.buildSnapshot(id, Instant.now())
                .ifPresent(snapshot -> sseHub.sendSingle(id, emitter, "snapshot", snapshot));
        return emitter;
    }
}
