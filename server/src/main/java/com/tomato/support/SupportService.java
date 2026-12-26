package com.tomato.support;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import com.tomato.dispatch.OrderAssignmentStore;
import com.tomato.dispatch.RestaurantCoords;
import com.tomato.location.LocationReader;
import com.tomato.order.OrderEventRecord;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.tracking.EtaCalculator;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class SupportService {

    private final OrderReader orderReader;
    private final OrderAssignmentStore assignmentStore;
    private final LocationReader locationReader;
    private final EtaCalculator etaCalculator;
    private final DelayReasonEvaluator delayEvaluator;
    private final SupportResponder responder;

    public SupportService(
            OrderReader orderReader,
            OrderAssignmentStore assignmentStore,
            LocationReader locationReader,
            EtaCalculator etaCalculator,
            DelayReasonEvaluator delayEvaluator,
            SupportResponder responder) {
        this.orderReader = orderReader;
        this.assignmentStore = assignmentStore;
        this.locationReader = locationReader;
        this.etaCalculator = etaCalculator;
        this.delayEvaluator = delayEvaluator;
        this.responder = responder;
    }

    public record SupportAnswer(
            UUID orderId,
            OrderStatus status,
            EtaCalculator.EtaEstimate eta,
            List<DetectedDelay> delays,
            String answer
    ) {
    }

    public SupportAnswer ask(AuthPrincipal actor, UUID orderId, String question, Instant now) {
        OrderRecord order = orderReader.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));

        // Server enforces ownership — never trust an order ID chosen by a model.
        boolean allowed = actor.role() == Role.ADMIN
                || (actor.role() == Role.CUSTOMER && order.customerId().equals(actor.userId()));
        if (!allowed) {
            throw ApiException.forbidden("ORDER_ACCESS_DENIED", "You do not have access to this order");
        }

        List<OrderEventRecord> timeline = orderReader.findEvents(orderId);
        RestaurantCoords restaurant = assignmentStore.getRestaurantCoords(order.restaurantId())
                .orElse(new RestaurantCoords(order.dropLat(), order.dropLng()));
        Optional<LocationReader.RiderLocation> riderLoc = order.riderId() == null
                ? Optional.empty()
                : locationReader.getRiderLocation(order.riderId());
        EtaCalculator.EtaEstimate eta = etaCalculator.estimate(order, restaurant, riderLoc, now);

        OrderSupportContext ctx = new OrderSupportContext(order, timeline, riderLoc, eta, now);
        List<DetectedDelay> delays = delayEvaluator.evaluate(ctx);
        String answer = responder.respond(ctx, delays, question);

        return new SupportAnswer(order.id(), order.status(), eta, delays, answer);
    }
}
