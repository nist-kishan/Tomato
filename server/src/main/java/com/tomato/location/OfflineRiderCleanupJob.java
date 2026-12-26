package com.tomato.location;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
@ConditionalOnProperty(name = "tomato.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class OfflineRiderCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(OfflineRiderCleanupJob.class);
    private static final Duration OFFLINE_THRESHOLD = Duration.ofSeconds(60);

    private final OfflineRiderCleaner cleaner;

    public OfflineRiderCleanupJob(OfflineRiderCleaner cleaner) {
        this.cleaner = cleaner;
    }

    @Scheduled(fixedDelayString = "${tomato.location.cleanup-interval-ms:5000}")
    public void cleanup() {
        long evicted = cleaner.evictStaleRiders(Instant.now().minus(OFFLINE_THRESHOLD));
        if (evicted > 0) {
            log.debug("Evicted {} offline riders from Redis GEO sets", evicted);
        }
    }
}
