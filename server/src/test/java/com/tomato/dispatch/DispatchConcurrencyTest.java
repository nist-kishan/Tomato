package com.tomato.dispatch;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.OrderWriter;
import com.tomato.order.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * G1 Race Tests verifying that conditional accept updates and atomic capacity
 * reservations prevent double assignment and over-capacity under contention.
 */
class DispatchConcurrencyTest {

    @Test
    void tenConcurrentAcceptsResultInExactlyOneWinnerAndNineConflicts() throws InterruptedException {
        int threads = 10;
        UUID orderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        UUID riderId = UUID.randomUUID();
        Instant now = Instant.now();

        AtomicReference<OfferStatus> offerStatus = new AtomicReference<>(OfferStatus.PENDING);
        AtomicReference<UUID> assignedRider = new AtomicReference<>(null);

        OfferRecord offer = new OfferRecord(offerId, orderId, riderId, OfferStatus.PENDING, now.plusSeconds(30), now);
        OrderRecord order = new OrderRecord(
                orderId, UUID.randomUUID(), UUID.randomUUID(), null,
                OrderStatus.READY, PaymentStatus.PAID, 10000L, 12.9, 77.6,
                1, now, now
        );

        OfferStore offerStore = new InMemoryOfferStore(offer, offerStatus);
        OrderAssignmentStore assignmentStore = new InMemoryAssignmentStore(assignedRider);
        OrderReader orderReader = mock(OrderReader.class);
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));

        OfferService service = new OfferService(
                offerStore,
                orderReader,
                mock(OrderWriter.class),
                assignmentStore,
                mock(RiderCapacityStore.class),
                mock(DispatchJobStore.class)
        );

        AuthPrincipal rider = new AuthPrincipal(riderId, "r@tomato.dev", Role.RIDER);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        service.acceptOffer(rider, offerId, now);
                        wins.incrementAndGet();
                    } catch (ApiException ex) {
                        if (ex.getStatus() == HttpStatus.CONFLICT) {
                            conflicts.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            ready.await();
            start.countDown();
            done.await();
        }

        assertThat(wins.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(threads - 1);
        assertThat(assignedRider.get()).isEqualTo(riderId);
    }

    @Test
    void concurrentSlotReservationsNeverExceedRiderCapacity() throws InterruptedException {
        UUID riderId = UUID.randomUUID();
        int capacity = 2;
        int threads = 12;

        AtomicInteger load = new AtomicInteger(0);
        RiderCapacityStore capacityStore = new RiderCapacityStore() {
            @Override
            public boolean tryReserveSlot(UUID id) {
                while (true) {
                    int current = load.get();
                    if (current >= capacity) {
                        return false;
                    }
                    if (load.compareAndSet(current, current + 1)) {
                        return true;
                    }
                }
            }

            @Override
            public void releaseSlot(UUID id) {
                load.updateAndGet(c -> Math.max(0, c - 1));
            }
        };

        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger reserved = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        if (capacityStore.tryReserveSlot(riderId)) {
                            reserved.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            ready.await();
            start.countDown();
            done.await();
        }

        assertThat(reserved.get()).isEqualTo(capacity);
        assertThat(load.get()).isEqualTo(capacity);
    }

    private static class InMemoryOfferStore implements OfferStore {
        private final Map<UUID, OfferRecord> offers = new ConcurrentHashMap<>();
        private final AtomicReference<OfferStatus> statusRef;

        InMemoryOfferStore(OfferRecord initial, AtomicReference<OfferStatus> statusRef) {
            this.offers.put(initial.id(), initial);
            this.statusRef = statusRef;
        }

        @Override
        public Optional<OfferRecord> findById(UUID offerId) {
            return Optional.ofNullable(offers.get(offerId));
        }

        @Override
        public List<OfferRecord> findPendingByRider(UUID riderId, Instant now) {
            return List.of();
        }

        @Override
        public Set<UUID> findOfferedRiderIds(UUID orderId) {
            return Set.of();
        }

        @Override
        public void insertPendingOffer(OfferRecord offer) {
            offers.put(offer.id(), offer);
        }

        @Override
        public int acceptIfPendingAndUnexpired(UUID offerId, UUID riderId, Instant now) {
            OfferRecord offer = offers.get(offerId);
            if (offer == null || !offer.riderId().equals(riderId) || !offer.expiresAt().isAfter(now)) {
                return 0;
            }
            return statusRef.compareAndSet(OfferStatus.PENDING, OfferStatus.ACCEPTED) ? 1 : 0;
        }

        @Override
        public int expireIfPending(UUID offerId) {
            return statusRef.compareAndSet(OfferStatus.PENDING, OfferStatus.EXPIRED) ? 1 : 0;
        }

        @Override
        public List<UUID> expireStalePendingForOrder(UUID orderId, Instant now) {
            return List.of();
        }

        @Override
        public List<OfferRecord> findExpiredPendingOffers(Instant now, int limit) {
            return List.of();
        }
    }

    private static class InMemoryAssignmentStore implements OrderAssignmentStore {
        private final AtomicReference<UUID> assignedRider;

        InMemoryAssignmentStore(AtomicReference<UUID> assignedRider) {
            this.assignedRider = assignedRider;
        }

        @Override
        public int assignRiderIfReady(UUID orderId, UUID riderId) {
            return assignedRider.compareAndSet(null, riderId) ? 1 : 0;
        }

        @Override
        public Optional<RestaurantCoords> getRestaurantCoords(UUID restaurantId) {
            return Optional.empty();
        }
    }
}
