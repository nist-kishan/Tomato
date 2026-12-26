package com.tomato.dispatch;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.RiderEntity;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import jakarta.persistence.EntityManager;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderProfileController {

    private final EntityManager em;

    public RiderProfileController(EntityManager em) {
        this.em = em;
    }

    public record RiderProfileResponse(UUID id, int capacity, int load) {
    }

    @GetMapping("/me")
    public RiderProfileResponse getMyProfile(@AuthenticationPrincipal AuthPrincipal actor) {
        if (actor.role() != Role.RIDER) {
            throw ApiException.forbidden("RIDER_REQUIRED", "Only riders can access rider profile");
        }
        return Optional.ofNullable(em.find(RiderEntity.class, actor.userId()))
                .map(r -> new RiderProfileResponse(r.getUserId(), r.getCapacity(), r.getLoad()))
                .orElseThrow(() -> ApiException.notFound("RIDER_NOT_FOUND", "Rider profile not found"));
    }
}
