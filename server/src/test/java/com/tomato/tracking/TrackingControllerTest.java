package com.tomato.tracking;

import com.tomato.auth.JwtService;
import com.tomato.auth.Role;
import com.tomato.auth.SecurityConfig;
import com.tomato.auth.TokenIssuer;
import com.tomato.common.GlobalExceptionHandler;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TrackingController.class)
@Import({SecurityConfig.class, JwtService.class, SseHub.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600"
})
class TrackingControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokenIssuer;

    @MockitoBean
    private OrderReader orderReader;

    @MockitoBean
    private TrackingSnapshotService snapshotService;

    private OrderRecord orderFor(UUID orderId, UUID customerId) {
        return new OrderRecord(
                orderId, customerId, UUID.randomUUID(), null,
                OrderStatus.READY, PaymentStatus.PAID, 25000L, 12.97, 77.59,
                1, Instant.now(), Instant.now()
        );
    }

    @Test
    void owningCustomerCanSubscribe() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(customerId, "c@tomato.dev", Role.CUSTOMER);

        when(orderReader.findById(orderId)).thenReturn(Optional.of(orderFor(orderId, customerId)));
        when(snapshotService.buildSnapshot(eq(orderId), any())).thenReturn(Optional.empty());

        mvc.perform(get("/api/orders/{id}/track", orderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void differentCustomerIsRejectedWith403() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID intruderId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(intruderId, "other@tomato.dev", Role.CUSTOMER);

        when(orderReader.findById(orderId)).thenReturn(Optional.of(orderFor(orderId, ownerId)));

        mvc.perform(get("/api/orders/{id}/track", orderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("TRACKING_ACCESS_DENIED"));
    }

    @Test
    void adminCanSubscribeToAnyOrder() throws Exception {
        UUID orderId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(UUID.randomUUID(), "admin@tomato.dev", Role.ADMIN);

        when(orderReader.findById(orderId)).thenReturn(Optional.of(orderFor(orderId, UUID.randomUUID())));
        when(snapshotService.buildSnapshot(eq(orderId), any())).thenReturn(Optional.empty());

        mvc.perform(get("/api/orders/{id}/track", orderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }
}
