package com.tomato.dispatch;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@ConditionalOnProperty(name = "tomato.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class DispatchScheduler {

    private static final int EXPIRY_BATCH_SIZE = 50;

    private final DispatchWorkerService workerService;
    private final OfferService offerService;

    public DispatchScheduler(DispatchWorkerService workerService, OfferService offerService) {
        this.workerService = workerService;
        this.offerService = offerService;
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.expiry-interval-ms:2000}")
    public void runExpiry() {
        offerService.expireOverdueOffers(Instant.now(), EXPIRY_BATCH_SIZE);
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.worker-interval-ms:500}")
    public void runWorker() {
        Instant now = Instant.now();
        // Drain a small batch per tick without hogging the scheduler thread.
        for (int i = 0; i < 10; i++) {
            if (workerService.processNextJob(now).isEmpty()) {
                break;
            }
        }
    }
}
