package com.tomato.auth;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class UserRepository implements UserReader, UserWriter {

    private final EntityManager em;

    public UserRepository(EntityManager em) {
        this.em = em;
    }

    @Override
    public Optional<UserRecord> findByEmail(String email) {
        List<UserEntity> rows = em.createQuery(
                        "SELECT u FROM UserEntity u WHERE u.email = :email", UserEntity.class)
                .setParameter("email", email)
                .getResultList();
        return rows.stream()
                .findFirst()
                .map(u -> new UserRecord(u.getId(), u.getEmail(), u.getRole(), u.getPasswordHash()));
    }

    @Override
    public boolean existsByEmail(String email) {
        Long count = em.createQuery(
                        "SELECT COUNT(u) FROM UserEntity u WHERE u.email = :email", Long.class)
                .setParameter("email", email)
                .getSingleResult();
        return count != null && count > 0;
    }

    @Override
    public void insertUser(UUID id, String email, Role role, String passwordHash) {
        em.persist(new UserEntity(id, email, role, passwordHash));
        em.flush();
    }

    @Override
    public void insertRider(UUID userId, int capacity) {
        em.persist(new RiderEntity(userId, capacity, 0));
        em.flush();
    }

    @Override
    public void insertRestaurant(UUID userId, String name, double lat, double lng) {
        em.persist(new RestaurantEntity(userId, name, lat, lng));
        em.flush();
    }
}
