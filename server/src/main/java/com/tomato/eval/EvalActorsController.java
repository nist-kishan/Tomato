package com.tomato.eval;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.auth.ActorProfile;
import com.tomato.auth.AuthService;
import com.tomato.auth.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Evaluation test hook matching the exact brief contract:
 * POST /api/eval/actors
 * Request:  {"riders": n, "restaurants": n, "customers": n, "near": {"lat", "lng"}, "rider_capacity": 2}
 * Response: {"riders": [{"id", "token", "capacity"}], "restaurants": [{"id", "token"}], "customers": [{"id", "token"}]}
 *
 * Enabled only when EVAL_HOOKS_ENABLED=true.
 */
@RestController
@RequestMapping("/api/eval")
@ConditionalOnProperty(name = "tomato.eval.hooks-enabled", havingValue = "true")
public class EvalActorsController {

    private static final double DEFAULT_LAT = 12.9716;
    private static final double DEFAULT_LNG = 77.5946;

    private final AuthService authService;

    public EvalActorsController(AuthService authService) {
        this.authService = authService;
    }

    public record NearLocation(double lat, double lng) {
    }

    public record BatchActorsRequest(
            @Min(0) @Max(500) Integer riders,
            @Min(0) @Max(500) Integer restaurants,
            @Min(0) @Max(500) Integer customers,
            NearLocation near,
            @JsonProperty("rider_capacity") @Min(1) @Max(20) Integer riderCapacity
    ) {
    }

    public record RiderActor(UUID id, String token, int capacity) {
    }

    public record SimpleActor(UUID id, String token) {
    }

    public record BatchActorsResponse(
            List<RiderActor> riders,
            List<SimpleActor> restaurants,
            List<SimpleActor> customers
    ) {
    }

    @PostMapping("/actors")
    @ResponseStatus(HttpStatus.CREATED)
    public BatchActorsResponse createActors(@Valid @RequestBody BatchActorsRequest request) {
        int riderCount = request.riders() == null ? 0 : request.riders();
        int restaurantCount = request.restaurants() == null ? 0 : request.restaurants();
        int customerCount = request.customers() == null ? 0 : request.customers();
        int capacity = request.riderCapacity() == null ? 2 : request.riderCapacity();
        double baseLat = request.near() == null ? DEFAULT_LAT : request.near().lat();
        double baseLng = request.near() == null ? DEFAULT_LNG : request.near().lng();

        String batchTag = UUID.randomUUID().toString().substring(0, 8);

        List<RiderActor> riders = new ArrayList<>(riderCount);
        for (int i = 0; i < riderCount; i++) {
            var res = authService.provisionEvalActor(
                    "rider-" + batchTag + "-" + i + "@eval.tomato.dev",
                    null,
                    Role.RIDER,
                    new ActorProfile(null, null, null, capacity)
            );
            riders.add(new RiderActor(res.userId(), res.token(), capacity));
        }

        List<SimpleActor> restaurants = new ArrayList<>(restaurantCount);
        for (int i = 0; i < restaurantCount; i++) {
            var res = authService.provisionEvalActor(
                    "restaurant-" + batchTag + "-" + i + "@eval.tomato.dev",
                    null,
                    Role.RESTAURANT,
                    new ActorProfile("Eval Restaurant " + i, baseLat, baseLng, null)
            );
            restaurants.add(new SimpleActor(res.userId(), res.token()));
        }

        List<SimpleActor> customers = new ArrayList<>(customerCount);
        for (int i = 0; i < customerCount; i++) {
            var res = authService.provisionEvalActor(
                    "customer-" + batchTag + "-" + i + "@eval.tomato.dev",
                    null,
                    Role.CUSTOMER,
                    new ActorProfile(null, null, null, null)
            );
            customers.add(new SimpleActor(res.userId(), res.token()));
        }

        return new BatchActorsResponse(riders, restaurants, customers);
    }
}
