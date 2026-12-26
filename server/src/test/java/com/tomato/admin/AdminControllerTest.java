package com.tomato.admin;

import com.tomato.auth.JwtService;
import com.tomato.auth.Role;
import com.tomato.auth.SecurityConfig;
import com.tomato.auth.TokenIssuer;
import com.tomato.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AdminController.class)
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600"
})
class AdminControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokenIssuer;

    @MockitoBean
    private JdbcClient jdbc;

    @Test
    void customerCannotAccessAdminDashboard() throws Exception {
        String token = tokenIssuer.issueToken(UUID.randomUUID(), "c@tomato.dev", Role.CUSTOMER);
        mvc.perform(get("/api/admin/dashboard")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ADMIN_REQUIRED"));
    }

    @Test
    void riderCannotAccessAdminUsers() throws Exception {
        String token = tokenIssuer.issueToken(UUID.randomUUID(), "r@tomato.dev", Role.RIDER);
        mvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ADMIN_REQUIRED"));
    }
}
