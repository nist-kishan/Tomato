package com.tomato.support;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.auth.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/support")
public class SupportController {

    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    public record AskSupportRequest(
            @JsonProperty("order_id") @NotNull UUID orderId,
            @NotBlank String question
    ) {
    }

    @PostMapping("/ask")
    public SupportService.SupportAnswer ask(
            @AuthenticationPrincipal AuthPrincipal actor,
            @Valid @RequestBody AskSupportRequest request) {
        return supportService.ask(actor, request.orderId(), request.question(), Instant.now());
    }
}
