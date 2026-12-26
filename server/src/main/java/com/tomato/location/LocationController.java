package com.tomato.location;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class LocationController {

    private final LocationWriter locationWriter;

    public LocationController(LocationWriter locationWriter) {
        this.locationWriter = locationWriter;
    }

    public record PingRequest(
            @DecimalMin("-90.0") @DecimalMax("90.0") double lat,
            @DecimalMin("-180.0") @DecimalMax("180.0") double lng
    ) {
    }

    @PostMapping("/riders/{id}/location")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateRiderLocation(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable UUID id,
            @Valid @RequestBody PingRequest request) {
        validateFinite(request.lat(), request.lng());
        if (actor.role() == Role.ADMIN) {
            locationWriter.recordPing(id, request.lat(), request.lng(), Instant.now());
            return;
        }
        if (actor.role() != Role.RIDER) {
            throw ApiException.forbidden("RIDER_REQUIRED", "Only riders can submit location pings");
        }
        if (!actor.userId().equals(id)) {
            throw ApiException.forbidden("RIDER_MISMATCH", "Cannot update another rider's location");
        }
        locationWriter.recordPing(actor.userId(), request.lat(), request.lng(), Instant.now());
    }

    @PostMapping("/locations/ping")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ping(
            @AuthenticationPrincipal AuthPrincipal actor,
            @Valid @RequestBody PingRequest request) {
        validateFinite(request.lat(), request.lng());
        if (actor.role() != Role.RIDER) {
            throw ApiException.forbidden("RIDER_REQUIRED", "Only riders can submit location pings");
        }
        locationWriter.recordPing(actor.userId(), request.lat(), request.lng(), Instant.now());
    }

    private static void validateFinite(double lat, double lng) {
        if (!Double.isFinite(lat) || !Double.isFinite(lng)
                || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
            throw ApiException.badRequest("INVALID_COORDINATES", "lat must be in [-90, 90] and lng in [-180, 180]");
        }
    }
}
