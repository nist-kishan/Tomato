package com.tomato.location;

import java.time.Instant;

public interface OfflineRiderCleaner {
    long evictStaleRiders(Instant cutoff);
}
