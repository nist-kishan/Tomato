package com.tomato.dispatch;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dispatch_jobs")
public class DispatchJobEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "order_id", nullable = false, unique = true)
    private UUID orderId;

    @Column(name = "run_at", nullable = false)
    private Instant runAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected DispatchJobEntity() {
    }

    public DispatchJobEntity(UUID id, UUID orderId, Instant runAt, int attempts) {
        this.id = id;
        this.orderId = orderId;
        this.runAt = runAt;
        this.attempts = attempts;
    }

    public DispatchJobRecord toRecord() {
        return new DispatchJobRecord(id, orderId, runAt, attempts);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public Instant getRunAt() {
        return runAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
