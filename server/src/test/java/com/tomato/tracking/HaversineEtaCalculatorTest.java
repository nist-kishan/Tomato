package com.tomato.tracking;

import com.tomato.dispatch.RestaurantCoords;
import com.tomato.location.LocationReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.PaymentStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class HaversineEtaCalculatorTest {

    private final HaversineEtaCalculator calculator = new HaversineEtaCalculator();
    private final RestaurantCoords restaurant = new RestaurantCoords(12.9716, 77.5946);

    private OrderRecord order(OrderStatus status, Instant createdAt) {
        return new OrderRecord(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                status, PaymentStatus.PAID, 25000L, 12.9900, 77.6100,
                1, createdAt, createdAt
        );
    }

    @Test
    void deliveredAndCancelledReturnZeroEta() {
        Instant now = Instant.now();
        assertThat(calculator.estimate(order(OrderStatus.DELIVERED, now), restaurant, Optional.empty(), now).minutes())
                .isZero();
        assertThat(calculator.estimate(order(OrderStatus.CANCELLED, now), restaurant, Optional.empty(), now).minutes())
                .isZero();
    }

    @Test
    void beforePickupIncludesPrepAndRiderToRestaurantLeg() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        OrderRecord accepted = order(OrderStatus.ACCEPTED, now);
        LocationReader.RiderLocation riderNear = new LocationReader.RiderLocation(accepted.riderId(), 12.9600, 77.5800);

        EtaCalculator.EtaEstimate withRider = calculator.estimate(accepted, restaurant, Optional.of(riderNear), now);
        EtaCalculator.EtaEstimate withoutRider = calculator.estimate(accepted, restaurant, Optional.empty(), now);

        assertThat(withRider.remainingDistanceKm()).isGreaterThan(withoutRider.remainingDistanceKm());
        assertThat(withRider.minutes()).isGreaterThanOrEqualTo(12L);
    }

    @Test
    void pickedUpUsesRiderToDropDistanceOnly() {
        Instant now = Instant.parse("2026-12-25T10:15:00Z");
        OrderRecord pickedUp = order(OrderStatus.PICKED_UP, now.minusSeconds(900));
        LocationReader.RiderLocation almostThere = new LocationReader.RiderLocation(pickedUp.riderId(), 12.9895, 77.6095);

        EtaCalculator.EtaEstimate eta = calculator.estimate(pickedUp, restaurant, Optional.of(almostThere), now);
        assertThat(eta.remainingDistanceKm()).isLessThan(0.5);
        assertThat(eta.minutes()).isEqualTo(1L);
    }
}
