package com.tomato.dispatch;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderProfileController {

    private final JdbcClient jdbc;

    public RiderProfileController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record RiderProfileResponse(UUID id, int capacity, int load) {
    }

    @GetMapping("/me")
    public RiderProfileResponse getMyProfile(@AuthenticationPrincipal AuthPrincipal actor) {
        if (actor.role() != Role.RIDER) {
            throw ApiException.forbidden("RIDER_REQUIRED", "Only riders can access rider profile");
        }
        return jdbc.sql("SELECT user_id, capacity, load FROM riders WHERE user_id = :id")
                .param("id", actor.userId())
                .query((rs, rowNum) -> new RiderProfileResponse(
                        rs.getObject("user_id", UUID.class),
                        rs.getInt("capacity"),
                        rs.getInt("load")
                ))
                .optional()
                .orElseThrow(() -> ApiException.notFound("RIDER_NOT_FOUND", "Rider profile not found"));
    }
}
