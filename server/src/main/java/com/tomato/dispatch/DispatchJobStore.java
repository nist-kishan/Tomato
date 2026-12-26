package com.tomato.dispatch;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface DispatchJobStore {
    Optional<DispatchJobRecord> claimDueJob(Instant now);

    void rescheduleJob(UUID jobId, Instant nextRunAt);

    void rescheduleByOrderId(UUID orderId, Instant nextRunAt);

    void deleteByOrderId(UUID orderId);
}
