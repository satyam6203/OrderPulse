package com.TomatoLive.Auth.Controller;

import com.TomatoLive.Auth.DTO.AuthResponse;
import com.TomatoLive.Auth.DTO.LoginRequest;
import com.TomatoLive.Auth.DTO.RegisterRequest;
import com.TomatoLive.Auth.Exception.AuthExceptionHandler;
import com.TomatoLive.Auth.Exception.ForbiddenOperationException;
import com.TomatoLive.Auth.Exception.InvalidCredentialsException;
import com.TomatoLive.Auth.Service.AuthService;
import com.TomatoLive.User.Dto.UserResponse;
import com.TomatoLive.User.Enums.Role;
import com.TomatoLive.User.Enums.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private AuthService authService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AuthController controller = new AuthController(authService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AuthExceptionHandler())
                .build();
    }

    @Test
    void registerReturns201WithBearerTokens() throws Exception {
        UUID userId = UUID.randomUUID();
        UserResponse user = new UserResponse(
                userId, "Alice Doe", "alice@example.com", null,
                Role.CUSTOMER, UserStatus.ACTIVE, false, false, null,
                Instant.now(), Instant.now()
        );
        AuthResponse response = AuthResponse.bearer("access.jwt", 900, "refresh.opaque", 604800, user);
        when(authService.register(any(RegisterRequest.class), any(), any())).thenReturn(response);

        String body = """
                {
                  "fullName": "Alice Doe",
                  "email": "alice@example.com",
                  "password": "password123"
                }
                """;

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").value("access.jwt"))
                .andExpect(jsonPath("$.refreshToken").value("refresh.opaque"))
                .andExpect(jsonPath("$.user.id").value(userId.toString()));
    }

    @Test
    void registerValidationErrorReturnsConsistent400() throws Exception {
        String body = """
                {
                  "fullName": "",
                  "email": "invalid",
                  "password": "123"
                }
                """;

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.fullName").exists())
                .andExpect(jsonPath("$.details.email").exists())
                .andExpect(jsonPath("$.details.password").exists());
    }

    @Test
    void registerAdminReturns403() throws Exception {
        when(authService.register(any(RegisterRequest.class), any(), any()))
                .thenThrow(new ForbiddenOperationException("Self-registration as ADMIN is not allowed"));

        String body = """
                {
                  "fullName": "Mallory",
                  "email": "mallory@example.com",
                  "password": "password123",
                  "role": "ADMIN"
                }
                """;

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void loginReturns401OnInvalidCredentials() throws Exception {
        when(authService.login(any(LoginRequest.class), any(), any()))
                .thenThrow(new InvalidCredentialsException("Invalid email or password"));

        String body = """
                {
                  "email": "alice@example.com",
                  "password": "wrongpassword"
                }
                """;

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }
}
