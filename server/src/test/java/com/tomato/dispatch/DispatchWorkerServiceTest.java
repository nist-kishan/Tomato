package com.tomato.dispatch;

import com.tomato.location.LocationReader;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.OrderWriter;
import com.tomato.order.PaymentStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DispatchWorkerServiceTest {

    private final DispatchJobStore jobStore = mock(DispatchJobStore.class);
    private final OfferStore offerStore = mock(OfferStore.class);
    private final RiderCapacityStore capacityStore = mock(RiderCapacityStore.class);
    private final OrderAssignmentStore assignmentStore = mock(OrderAssignmentStore.class);
    private final OrderReader orderReader = mock(OrderReader.class);
    private final OrderWriter orderWriter = mock(OrderWriter.class);
    private final LocationReader locationReader = mock(LocationReader.class);

    private final DispatchWorkerService worker = new DispatchWorkerService(
            jobStore, offerStore, capacityStore, assignmentStore, orderReader, orderWriter, locationReader
    );

    private OrderRecord readyOrder(UUID orderId, UUID restaurantId) {
        return new OrderRecord(
                orderId, UUID.randomUUID(), restaurantId, null,
                OrderStatus.READY, PaymentStatus.PAID, 25000L, 12.9, 77.6,
                1, Instant.now(), Instant.now()
        );
    }

    @Test
    void widensSearchFrom3KmTo8KmAndSkipsOfferedAndFullRiders() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        UUID jobId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID alreadyOffered = UUID.randomUUID();
        UUID fullRider = UUID.randomUUID();
        UUID availableRider = UUID.randomUUID();

        when(jobStore.claimDueJob(now)).thenReturn(Optional.of(new DispatchJobRecord(jobId, orderId, now, 0)));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(readyOrder(orderId, restaurantId)));
        when(offerStore.findOfferedRiderIds(orderId)).thenReturn(Set.of(alreadyOffered));
        when(assignmentStore.getRestaurantCoords(restaurantId)).thenReturn(Optional.of(new RestaurantCoords(12.97, 77.59)));

        when(locationReader.findNearestOnlineRiders(12.97, 77.59, 3.0, now.minus(Duration.ofSeconds(60))))
                .thenReturn(List.of(alreadyOffered));
        when(locationReader.findNearestOnlineRiders(12.97, 77.59, 8.0, now.minus(Duration.ofSeconds(60))))
                .thenReturn(List.of(alreadyOffered, fullRider, availableRider));

        when(capacityStore.tryReserveSlot(fullRider)).thenReturn(false);
        when(capacityStore.tryReserveSlot(availableRider)).thenReturn(true);

        Optional<OfferRecord> result = worker.processNextJob(now);

        assertThat(result).isPresent();
        assertThat(result.get().riderId()).isEqualTo(availableRider);
        assertThat(result.get().expiresAt()).isEqualTo(now.plusSeconds(30));
        verify(offerStore).insertPendingOffer(result.get());
        verify(jobStore).rescheduleJob(jobId, now.plusSeconds(30));
    }

    @Test
    void noAvailableRiderReschedulesRetryAfter5Seconds() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        UUID jobId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();

        when(jobStore.claimDueJob(now)).thenReturn(Optional.of(new DispatchJobRecord(jobId, orderId, now, 0)));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(readyOrder(orderId, restaurantId)));
        when(offerStore.findOfferedRiderIds(orderId)).thenReturn(Set.of());
        when(assignmentStore.getRestaurantCoords(restaurantId)).thenReturn(Optional.of(new RestaurantCoords(12.97, 77.59)));
        when(locationReader.findNearestOnlineRiders(eq(12.97), eq(77.59), eq(3.0), any())).thenReturn(List.of());
        when(locationReader.findNearestOnlineRiders(eq(12.97), eq(77.59), eq(8.0), any())).thenReturn(List.of());

        Optional<OfferRecord> result = worker.processNextJob(now);

        assertThat(result).isEmpty();
        verify(jobStore).rescheduleJob(jobId, now.plusSeconds(5));
    }

    @Test
    void deletesJobWhenOrderAlreadyAssigned() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        UUID jobId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OrderRecord assigned = new OrderRecord(
                orderId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                OrderStatus.READY, PaymentStatus.PAID, 25000L, 12.9, 77.6,
                2, now, now
        );

        when(jobStore.claimDueJob(now)).thenReturn(Optional.of(new DispatchJobRecord(jobId, orderId, now, 0)));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(assigned));

        assertThat(worker.processNextJob(now)).isEmpty();
        verify(jobStore).deleteByOrderId(orderId);
    }

    @Test
    void expiresStalePendingOfferAndReleasesSlotBeforeDispatchingNextRider() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        UUID jobId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID staleRider = UUID.randomUUID();
        UUID nextRider = UUID.randomUUID();

        when(jobStore.claimDueJob(now)).thenReturn(Optional.of(new DispatchJobRecord(jobId, orderId, now, 1)));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(readyOrder(orderId, restaurantId)));
        when(offerStore.expireStalePendingForOrder(orderId, now)).thenReturn(List.of(staleRider));
        when(offerStore.findOfferedRiderIds(orderId)).thenReturn(Set.of(staleRider));
        when(assignmentStore.getRestaurantCoords(restaurantId)).thenReturn(Optional.of(new RestaurantCoords(12.97, 77.59)));
        when(locationReader.findNearestOnlineRiders(12.97, 77.59, 3.0, now.minus(Duration.ofSeconds(60))))
                .thenReturn(List.of(staleRider, nextRider));
        when(capacityStore.tryReserveSlot(nextRider)).thenReturn(true);

        Optional<OfferRecord> result = worker.processNextJob(now);

        assertThat(result).isPresent();
        assertThat(result.get().riderId()).isEqualTo(nextRider);
        verify(capacityStore).releaseSlot(staleRider);
    }

    @Test
    void startsNewRoundWhenAllNearbyRidersWereAlreadyOffered() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        UUID jobId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID onlyRider = UUID.randomUUID();

        when(jobStore.claimDueJob(now)).thenReturn(Optional.of(new DispatchJobRecord(jobId, orderId, now, 2)));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(readyOrder(orderId, restaurantId)));
        when(offerStore.findOfferedRiderIds(orderId)).thenReturn(Set.of(onlyRider));
        when(assignmentStore.getRestaurantCoords(restaurantId)).thenReturn(Optional.of(new RestaurantCoords(12.97, 77.59)));
        when(locationReader.findNearestOnlineRiders(eq(12.97), eq(77.59), eq(3.0), any())).thenReturn(List.of(onlyRider));
        when(locationReader.findNearestOnlineRiders(eq(12.97), eq(77.59), eq(8.0), any())).thenReturn(List.of(onlyRider));
        when(capacityStore.tryReserveSlot(onlyRider)).thenReturn(true);

        Optional<OfferRecord> result = worker.processNextJob(now);

        assertThat(result).isPresent();
        assertThat(result.get().riderId()).isEqualTo(onlyRider);
    }
}
