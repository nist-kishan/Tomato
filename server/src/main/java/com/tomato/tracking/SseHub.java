package com.tomato.tracking;

import com.tomato.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class SseHub {

    static final int MAX_PER_ORDER = 10;
    static final int MAX_GLOBAL = 500;

    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> emittersByOrder = new ConcurrentHashMap<>();
    private final AtomicInteger totalConnections = new AtomicInteger(0);

    public SseEmitter subscribe(UUID orderId, long timeoutMs) {
        if (totalConnections.get() >= MAX_GLOBAL) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SSE_LIMIT_REACHED", "Too many active tracking streams");
        }
        CopyOnWriteArrayList<SseEmitter> list =
                emittersByOrder.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>());
        if (list.size() >= MAX_PER_ORDER) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ORDER_SSE_LIMIT_REACHED", "Too many subscribers for this order");
        }

        SseEmitter emitter = new SseEmitter(timeoutMs);
        list.add(emitter);
        totalConnections.incrementAndGet();

        Runnable cleanup = () -> remove(orderId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());
        return emitter;
    }

    public Set<UUID> activeOrderIds() {
        return emittersByOrder.keySet();
    }

    public void sendEvent(UUID orderId, String eventName, Object payload) {
        List<SseEmitter> list = emittersByOrder.get(orderId);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            sendSingle(orderId, emitter, eventName, payload);
        }
    }

    public void sendSingle(UUID orderId, SseEmitter emitter, String eventName, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(payload));
        } catch (IOException | IllegalStateException ex) {
            remove(orderId, emitter);
        }
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emittersByOrder.get(orderId);
        if (list != null && list.remove(emitter)) {
            totalConnections.updateAndGet(c -> Math.max(0, c - 1));
            if (list.isEmpty()) {
                emittersByOrder.remove(orderId, list);
            }
        }
    }
}
