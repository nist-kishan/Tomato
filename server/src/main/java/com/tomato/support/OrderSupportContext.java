package com.tomato.support;

import com.tomato.location.LocationReader;
import com.tomato.order.OrderEventRecord;
import com.tomato.order.OrderRecord;
import com.tomato.tracking.EtaCalculator;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public record OrderSupportContext(
        OrderRecord order,
        List<OrderEventRecord> timeline,
        Optional<LocationReader.RiderLocation> riderLocation,
        EtaCalculator.EtaEstimate eta,
        Instant now
) {
    public Optional<Instant> firstEventTime(String type) {
        return timeline.stream()
                .filter(e -> type.equals(e.type()))
                .map(OrderEventRecord::createdAt)
                .findFirst();
    }

    public long countEvents(String type) {
        return timeline.stream().filter(e -> type.equals(e.type())).count();
    }
}
