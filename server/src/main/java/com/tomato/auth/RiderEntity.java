package com.tomato.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "riders")
public class RiderEntity {

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "capacity", nullable = false)
    private int capacity;

    @Column(name = "load", nullable = false)
    private int load;

    protected RiderEntity() {
    }

    public RiderEntity(UUID userId, int capacity, int load) {
        this.userId = userId;
        this.capacity = capacity;
        this.load = load;
    }

    public UUID getUserId() {
        return userId;
    }

    public int getCapacity() {
        return capacity;
    }

    public int getLoad() {
        return load;
    }
}
