package com.tomato.dispatch;

import com.tomato.auth.JwtService;
import com.tomato.auth.Role;
import com.tomato.auth.SecurityConfig;
import com.tomato.auth.TokenIssuer;
import com.tomato.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = OfferController.class)
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600"
})
class OfferControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokenIssuer;

    @MockitoBean
    private OfferService offerService;

    @Test
    void getRiderOffersMatchesExactBriefShape() throws Exception {
        UUID riderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(riderId, "r@tomato.dev", Role.RIDER);

        when(offerService.listPendingOffers(any(), any()))
                .thenReturn(List.of(new OfferRecord(offerId, orderId, riderId, OfferStatus.PENDING, Instant.now().plusSeconds(30), Instant.now())));

        mvc.perform(get("/api/riders/{id}/offers", riderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].offer_id").value(offerId.toString()))
                .andExpect(jsonPath("$.offers[0].order_id").value(orderId.toString()));
    }

    @Test
    void riderCannotReadAnotherRidersOffers() throws Exception {
        UUID otherRiderId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(UUID.randomUUID(), "me@tomato.dev", Role.RIDER);

        mvc.perform(get("/api/riders/{id}/offers", otherRiderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("RIDER_MISMATCH"));
    }

    @Test
    void acceptRiderOfferRouteWorks() throws Exception {
        UUID riderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(riderId, "r@tomato.dev", Role.RIDER);

        when(offerService.acceptOffer(any(), any(), any()))
                .thenReturn(new OfferRecord(offerId, orderId, riderId, OfferStatus.ACCEPTED, Instant.now().plusSeconds(20), Instant.now()));

        mvc.perform(post("/api/riders/{id}/offers/{offerId}/accept", riderId, offerId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }
}
