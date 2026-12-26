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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfferServiceTest {

    private final OfferStore offerStore = mock(OfferStore.class);
    private final OrderReader orderReader = mock(OrderReader.class);
    private final OrderWriter orderWriter = mock(OrderWriter.class);
    private final OrderAssignmentStore assignmentStore = mock(OrderAssignmentStore.class);
    private final RiderCapacityStore capacityStore = mock(RiderCapacityStore.class);
    private final DispatchJobStore jobStore = mock(DispatchJobStore.class);

    private final OfferService service = new OfferService(
            offerStore, orderReader, orderWriter, assignmentStore, capacityStore, jobStore
    );

    private OrderRecord readyOrder(UUID orderId) {
        return new OrderRecord(
                orderId, UUID.randomUUID(), UUID.randomUUID(), null,
                OrderStatus.READY, PaymentStatus.PAID, 25000L, 12.9, 77.6,
                1, Instant.now(), Instant.now()
        );
    }

    @Test
    void acceptUnexpiredOfferAssignsRiderAndDeletesJob() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        UUID riderId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        AuthPrincipal rider = new AuthPrincipal(riderId, "r@tomato.dev", Role.RIDER);
        OfferRecord offer = new OfferRecord(offerId, orderId, riderId, OfferStatus.PENDING, now.plusSeconds(20), now);

        when(offerStore.findById(offerId)).thenReturn(Optional.of(offer));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(readyOrder(orderId)));
        when(offerStore.acceptIfPendingAndUnexpired(offerId, riderId, now)).thenReturn(1);
        when(assignmentStore.assignRiderIfReady(orderId, riderId)).thenReturn(1);

        OfferRecord accepted = service.acceptOffer(rider, offerId, now);

        assertThat(accepted.status()).isEqualTo(OfferStatus.ACCEPTED);
        verify(jobStore).deleteByOrderId(orderId);
    }

    @Test
    void lateAcceptAfterTimeoutReturns409EvenIfExpiryJobHasNotRun() {
        Instant now = Instant.parse("2026-12-25T10:01:00Z");
        UUID riderId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        AuthPrincipal rider = new AuthPrincipal(riderId, "r@tomato.dev", Role.RIDER);
        OfferRecord offer = new OfferRecord(offerId, orderId, riderId, OfferStatus.PENDING, now.minusSeconds(1), now.minusSeconds(31));

        when(offerStore.findById(offerId)).thenReturn(Optional.of(offer));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(readyOrder(orderId)));
        when(offerStore.acceptIfPendingAndUnexpired(offerId, riderId, now)).thenReturn(0);

        assertThatThrownBy(() -> service.acceptOffer(rider, offerId, now))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("OFFER_UNAVAILABLE");
                });
        verify(assignmentStore, never()).assignRiderIfReady(orderId, riderId);
    }

    @Test
    void expiryReleasesSlotAndReschedulesDispatchJob() {
        Instant now = Instant.parse("2026-12-25T10:01:00Z");
        UUID riderId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        OfferRecord overdue = new OfferRecord(offerId, orderId, riderId, OfferStatus.PENDING, now.minusSeconds(2), now.minusSeconds(32));

        when(offerStore.findExpiredPendingOffers(now, 50)).thenReturn(List.of(overdue));
        when(orderReader.findByIdForUpdate(orderId)).thenReturn(Optional.of(readyOrder(orderId)));
        when(offerStore.expireIfPending(offerId)).thenReturn(1);

        int count = service.expireOverdueOffers(now, 50);

        assertThat(count).isEqualTo(1);
        verify(capacityStore).releaseSlot(riderId);
        verify(jobStore).rescheduleByOrderId(orderId, now);
    }
}
