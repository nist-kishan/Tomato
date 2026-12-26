package com.tomato.auth;

import com.tomato.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        AuthService.class,
        RiderProfileProvisioner.class,
        RestaurantProfileProvisioner.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "tomato.jwt.secret=0123456789abcdef0123456789abcdef",
        "tomato.jwt.expiration-seconds=3600"
})
class AuthControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokenIssuer;

    @MockitoBean
    private UserReader userReader;

    @MockitoBean
    private UserWriter userWriter;

    @Test
    void registerCustomerReturns201AndToken() throws Exception {
        when(userReader.existsByEmail("alice@tomato.dev")).thenReturn(false);

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@tomato.dev","password":"password123","role":"CUSTOMER"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.email").value("alice@tomato.dev"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void registerDuplicateEmailReturns409InErrorFormat() throws Exception {
        when(userReader.existsByEmail("dup@tomato.dev")).thenReturn(true);

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"dup@tomato.dev","password":"password123","role":"CUSTOMER"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("EMAIL_EXISTS"))
                .andExpect(jsonPath("$.error.message").isNotEmpty());
    }

    @Test
    void registerRestaurantMissingDetailsReturns400() throws Exception {
        when(userReader.existsByEmail("chef@tomato.dev")).thenReturn(false);

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"chef@tomato.dev","password":"password123","role":"RESTAURANT"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("RESTAURANT_DETAILS_REQUIRED"));
    }

    @Test
    void registerRestaurantOutOfRangeCoordsReturns400() throws Exception {
        when(userReader.existsByEmail("chef2@tomato.dev")).thenReturn(false);

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"chef2@tomato.dev","password":"password123","role":"RESTAURANT","restaurantName":"Bad Loc","lat":123.0,"lng":77.5}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_COORDINATES"));
    }

    @Test
    void registerAdminReturns403() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"root@tomato.dev","password":"password123","role":"ADMIN"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ADMIN_REGISTRATION_DISABLED"));
    }

    @Test
    void meWithoutTokenReturns401InErrorFormat() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void meWithValidTokenReturnsPrincipal() throws Exception {
        String token = tokenIssuer.issueToken(java.util.UUID.randomUUID(), "bob@tomato.dev", Role.RIDER);

        mvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("bob@tomato.dev"))
                .andExpect(jsonPath("$.role").value("RIDER"));
    }

    @Test
    void registerValidationErrorReturns400InErrorFormat() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","password":"short","role":"CUSTOMER"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details.email").exists())
                .andExpect(jsonPath("$.error.details.password").exists());
    }
}
