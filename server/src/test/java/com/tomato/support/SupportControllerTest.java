package com.tomato.support;

import com.tomato.auth.JwtService;
import com.tomato.auth.Role;
import com.tomato.auth.SecurityConfig;
import com.tomato.auth.TokenIssuer;
import com.tomato.common.GlobalExceptionHandler;
import com.tomato.dispatch.OrderAssignmentStore;
import com.tomato.location.LocationReader;
import com.tomato.order.OrderReader;
import com.tomato.order.OrderRecord;
import com.tomato.order.OrderStatus;
import com.tomato.order.PaymentStatus;
import com.tomato.tracking.HaversineEtaCalculator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = SupportController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        SupportService.class,
        HaversineEtaCalculator.class,
        DefaultDelayReasonRules.class,
        DelayReasonEvaluator.class,
        TemplateSupportResponder.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600"
})
class SupportControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokenIssuer;

    @MockitoBean
    private OrderReader orderReader;

    @MockitoBean
    private OrderAssignmentStore assignmentStore;

    @MockitoBean
    private LocationReader locationReader;

    @Test
    void ownerReceivesTemplateAnswerWithDelayReason() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(customerId, "c@tomato.dev", Role.CUSTOMER);
        OrderRecord order = new OrderRecord(
                orderId, customerId, UUID.randomUUID(), null,
                OrderStatus.PLACED, PaymentStatus.PENDING, 25000L, 12.97, 77.59,
                0, Instant.now(), Instant.now()
        );

        when(orderReader.findById(orderId)).thenReturn(Optional.of(order));
        when(orderReader.findEvents(orderId)).thenReturn(List.of());
        when(assignmentStore.getRestaurantCoords(order.restaurantId())).thenReturn(Optional.empty());

        mvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"order_id\":\"" + orderId + "\",\"question\":\"Where is my order?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.delays[0].reason").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.answer").isNotEmpty());
    }

    @Test
    void nonOwnerIsRejectedWith403() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        String token = tokenIssuer.issueToken(otherId, "intruder@tomato.dev", Role.CUSTOMER);
        OrderRecord order = new OrderRecord(
                orderId, ownerId, UUID.randomUUID(), null,
                OrderStatus.PLACED, PaymentStatus.PENDING, 25000L, 12.97, 77.59,
                0, Instant.now(), Instant.now()
        );

        when(orderReader.findById(orderId)).thenReturn(Optional.of(order));

        mvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"order_id\":\"" + orderId + "\",\"question\":\"Where is my order?\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ORDER_ACCESS_DENIED"));
    }
}
