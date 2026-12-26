package com.tomato.tracking;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "tomato.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class TrackingBroadcastJob {

    private final SseHub sseHub;
    private final TrackingSnapshotService snapshotService;

    public TrackingBroadcastJob(SseHub sseHub, TrackingSnapshotService snapshotService) {
        this.sseHub = sseHub;
        this.snapshotService = snapshotService;
    }

    @Scheduled(fixedDelayString = "${tomato.tracking.broadcast-interval-ms:3000}")
    public void broadcastUpdates() {
        Instant now = Instant.now();
        for (UUID orderId : sseHub.activeOrderIds()) {
            snapshotService.buildSnapshot(orderId, now).ifPresent(snapshot -> {
                sseHub.sendEvent(orderId, "status", Map.of("status", snapshot.status()));
                if (snapshot.location() != null) {
                    sseHub.sendEvent(orderId, "location", snapshot.location());
                }
                sseHub.sendEvent(orderId, "eta", snapshot.eta());
            });
        }
    }

    @Scheduled(fixedDelayString = "${tomato.tracking.heartbeat-interval-ms:15000}")
    public void sendHeartbeats() {
        Instant now = Instant.now();
        for (UUID orderId : sseHub.activeOrderIds()) {
            sseHub.sendEvent(orderId, "heartbeat", Map.of("ts", now.toString()));
        }
    }
}
