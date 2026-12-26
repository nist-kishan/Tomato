package com.tomato.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class OrderEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "restaurant_id", nullable = false)
    private UUID restaurantId;

    @Column(name = "rider_id")
    private UUID riderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 32)
    private PaymentStatus paymentStatus;

    @Column(name = "total", nullable = false)
    private long total;

    @Column(name = "drop_lat", nullable = false)
    private double dropLat;

    @Column(name = "drop_lng", nullable = false)
    private double dropLng;

    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    protected OrderEntity() {
    }

    public OrderEntity(
            UUID id,
            UUID customerId,
            UUID restaurantId,
            UUID riderId,
            OrderStatus status,
            PaymentStatus paymentStatus,
            long total,
            double dropLat,
            double dropLng,
            int version) {
        this.id = id;
        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.riderId = riderId;
        this.status = status;
        this.paymentStatus = paymentStatus;
        this.total = total;
        this.dropLat = dropLat;
        this.dropLng = dropLng;
        this.version = version;
    }

    public OrderRecord toRecord() {
        return new OrderRecord(
                id, customerId, restaurantId, riderId,
                status, paymentStatus, total, dropLat, dropLng,
                version, createdAt, updatedAt
        );
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getRestaurantId() {
        return restaurantId;
    }

    public UUID getRiderId() {
        return riderId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public long getTotal() {
        return total;
    }

    public double getDropLat() {
        return dropLat;
    }

    public double getDropLng() {
        return dropLng;
    }

    public int getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
