package com.tomato.location;

import java.time.Instant;
import java.util.UUID;

public interface LocationWriter {
    void recordPing(UUID riderId, double lat, double lng, Instant seenAt);
}
