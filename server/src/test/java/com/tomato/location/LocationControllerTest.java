package com.tomato.location;

import com.tomato.auth.JwtService;
import com.tomato.auth.Role;
import com.tomato.auth.SecurityConfig;
import com.tomato.auth.TokenIssuer;
import com.tomato.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = LocationController.class)
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600"
})
class LocationControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokenIssuer;

    @MockitoBean
    private LocationWriter locationWriter;

    @Test
    void riderPingReturns204AndWritesLocation() throws Exception {
        UUID riderId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(riderId, "rider@tomato.dev", Role.RIDER);

        mvc.perform(post("/api/locations/ping")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat":12.9716,"lng":77.5946}
                                """))
                .andExpect(status().isNoContent());

        verify(locationWriter).recordPing(eq(riderId), eq(12.9716), eq(77.5946), any(Instant.class));
    }

    @Test
    void customerPingReturns403() throws Exception {
        String token = tokenIssuer.issueToken(UUID.randomUUID(), "cust@tomato.dev", Role.CUSTOMER);

        mvc.perform(post("/api/locations/ping")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat":12.9716,"lng":77.5946}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("RIDER_REQUIRED"));
    }

    @Test
    void invalidLatitudeReturns400() throws Exception {
        String token = tokenIssuer.issueToken(UUID.randomUUID(), "rider@tomato.dev", Role.RIDER);

        mvc.perform(post("/api/locations/ping")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat":99.0,"lng":77.5946}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void riderLocationBriefRouteSucceedsAndBlocksOtherRiders() throws Exception {
        UUID riderId = UUID.randomUUID();
        UUID otherRiderId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(riderId, "rider@tomato.dev", Role.RIDER);

        mvc.perform(post("/api/riders/{id}/location", riderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat":12.9716,"lng":77.5946}
                                """))
                .andExpect(status().isNoContent());

        mvc.perform(post("/api/riders/{id}/location", otherRiderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat":12.9716,"lng":77.5946}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("RIDER_MISMATCH"));
    }
}
