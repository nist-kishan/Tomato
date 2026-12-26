package com.tomato.auth;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class UserRepository implements UserReader, UserWriter {

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UserRecord> findByEmail(String email) {
        return jdbc.sql("SELECT id, email, role, password_hash FROM users WHERE email = :email")
                .param("email", email)
                .query((rs, rowNum) -> new UserRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        Role.valueOf(rs.getString("role")),
                        rs.getString("password_hash")
                ))
                .optional();
    }

    @Override
    public boolean existsByEmail(String email) {
        Integer count = jdbc.sql("SELECT COUNT(*) FROM users WHERE email = :email")
                .param("email", email)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    @Override
    public void insertUser(UUID id, String email, Role role, String passwordHash) {
        jdbc.sql("""
                        INSERT INTO users (id, email, role, password_hash)
                        VALUES (:id, :email, :role, :passwordHash)
                        """)
                .param("id", id)
                .param("email", email)
                .param("role", role.name())
                .param("passwordHash", passwordHash)
                .update();
    }

    @Override
    public void insertRider(UUID userId, int capacity) {
        jdbc.sql("""
                        INSERT INTO riders (user_id, capacity, load)
                        VALUES (:userId, :capacity, 0)
                        """)
                .param("userId", userId)
                .param("capacity", capacity)
                .update();
    }

    @Override
    public void insertRestaurant(UUID userId, String name, double lat, double lng) {
        jdbc.sql("""
                        INSERT INTO restaurants (user_id, name, lat, lng)
                        VALUES (:userId, :name, :lat, :lng)
                        """)
                .param("userId", userId)
                .param("name", name)
                .param("lat", lat)
                .param("lng", lng)
                .update();
    }
}
