package com.tomato.eval;

import com.tomato.auth.AuthService;
import com.tomato.auth.JwtService;
import com.tomato.auth.Role;
import com.tomato.auth.SecurityConfig;
import com.tomato.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = EvalActorsController.class)
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600",
        "tomato.eval.hooks-enabled=true"
})
class EvalActorsControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuthService authService;

    @Test
    void batchCreateActorsMatchesExactBriefContract() throws Exception {
        when(authService.provisionEvalActor(anyString(), any(), eq(Role.RIDER), any()))
                .thenAnswer(inv -> new AuthService.AuthResult("rider-tok", UUID.randomUUID(), inv.getArgument(0), Role.RIDER));
        when(authService.provisionEvalActor(anyString(), any(), eq(Role.RESTAURANT), any()))
                .thenAnswer(inv -> new AuthService.AuthResult("rest-tok", UUID.randomUUID(), inv.getArgument(0), Role.RESTAURANT));
        when(authService.provisionEvalActor(anyString(), any(), eq(Role.CUSTOMER), any()))
                .thenAnswer(inv -> new AuthService.AuthResult("cust-tok", UUID.randomUUID(), inv.getArgument(0), Role.CUSTOMER));

        mvc.perform(post("/api/eval/actors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "riders": 2,
                                  "restaurants": 1,
                                  "customers": 1,
                                  "near": {"lat": 12.9716, "lng": 77.5946},
                                  "rider_capacity": 2
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riders.length()").value(2))
                .andExpect(jsonPath("$.riders[0].id").isNotEmpty())
                .andExpect(jsonPath("$.riders[0].token").value("rider-tok"))
                .andExpect(jsonPath("$.riders[0].capacity").value(2))
                .andExpect(jsonPath("$.restaurants.length()").value(1))
                .andExpect(jsonPath("$.restaurants[0].id").isNotEmpty())
                .andExpect(jsonPath("$.restaurants[0].token").value("rest-tok"))
                .andExpect(jsonPath("$.customers.length()").value(1))
                .andExpect(jsonPath("$.customers[0].id").isNotEmpty())
                .andExpect(jsonPath("$.customers[0].token").value("cust-tok"));
    }
}
