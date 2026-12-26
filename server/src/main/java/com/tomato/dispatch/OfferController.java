package com.tomato.dispatch;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.common.ApiException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class OfferController {

    private final OfferService offerService;

    public OfferController(OfferService offerService) {
        this.offerService = offerService;
    }

    public record OfferItem(
            @JsonProperty("offer_id") UUID offerId,
            @JsonProperty("order_id") UUID orderId
    ) {
    }

    public record OffersResponse(List<OfferItem> offers) {
    }

    @GetMapping("/riders/{id}/offers")
    public OffersResponse listRiderOffers(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable UUID id) {
        enforceRiderAccess(actor, id);
        AuthPrincipal target = new AuthPrincipal(id, actor.email(), Role.RIDER);
        List<OfferItem> items = offerService.listPendingOffers(target, Instant.now()).stream()
                .map(o -> new OfferItem(o.id(), o.orderId()))
                .toList();
        return new OffersResponse(items);
    }

    @PostMapping("/riders/{id}/offers/{offerId}/accept")
    public OfferRecord acceptRiderOffer(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable UUID id,
            @PathVariable UUID offerId) {
        enforceRiderAccess(actor, id);
        AuthPrincipal target = new AuthPrincipal(id, actor.email(), Role.RIDER);
        return offerService.acceptOffer(target, offerId, Instant.now());
    }

    @GetMapping("/offers")
    public List<OfferRecord> listPendingOffers(@AuthenticationPrincipal AuthPrincipal actor) {
        return offerService.listPendingOffers(actor, Instant.now());
    }

    @PostMapping("/offers/{id}/accept")
    public OfferRecord acceptOffer(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable UUID id) {
        return offerService.acceptOffer(actor, id, Instant.now());
    }

    private static void enforceRiderAccess(AuthPrincipal actor, UUID riderId) {
        if (actor.role() == Role.ADMIN) {
            return;
        }
        if (actor.role() != Role.RIDER) {
            throw ApiException.forbidden("RIDER_REQUIRED", "Only riders can access rider offers");
        }
        if (!actor.userId().equals(riderId)) {
            throw ApiException.forbidden("RIDER_MISMATCH", "Cannot access another rider's offers");
        }
    }
}
