package com.tomato.order;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class IdempotencyRepository implements IdempotencyStore {

    private final EntityManager em;

    public IdempotencyRepository(EntityManager em) {
        this.em = em;
    }

    @Override
    public Optional<Entry> find(UUID customerId, String key) {
        List<IdempotencyKeyEntity> rows = em.createQuery(
                        "SELECT k FROM IdempotencyKeyEntity k WHERE k.customerId = :customerId AND k.key = :key",
                        IdempotencyKeyEntity.class)
                .setParameter("customerId", customerId)
                .setParameter("key", key)
                .getResultList();
        return rows.stream()
                .findFirst()
                .map(k -> new Entry(k.getCustomerId(), k.getKey(), k.getRequestHash(), k.getOrderId()));
    }

    @Override
    public void save(UUID customerId, String key, String requestHash, UUID orderId) {
        em.persist(new IdempotencyKeyEntity(UUID.randomUUID(), customerId, key, requestHash, orderId));
        em.flush();
    }
}
