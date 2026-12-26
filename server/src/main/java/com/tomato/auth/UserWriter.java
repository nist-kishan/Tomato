package com.tomato.auth;

import java.util.UUID;

public interface UserWriter {
    void insertUser(UUID id, String email, Role role, String passwordHash);

    void insertRider(UUID userId, int capacity);

    void insertRestaurant(UUID userId, String name, double lat, double lng);
}
