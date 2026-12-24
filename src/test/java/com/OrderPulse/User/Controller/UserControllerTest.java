package com.OrderPulse.User.Controller;

import com.OrderPulse.User.Dto.CreateUserRequest;
import com.OrderPulse.User.Dto.UserResponse;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Exception.EmailAlreadyExistsException;
import com.OrderPulse.User.Exception.UserExceptionHandler;
import com.OrderPulse.User.Exception.UserNotFoundException;
import com.OrderPulse.User.Service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock
    private UserService userService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        UserController controller = new UserController(userService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new UserExceptionHandler())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();
    }

    @Test
    void createUserReturns201WithLocationHeader() throws Exception {
        UUID userId = UUID.randomUUID();
        UserResponse response = new UserResponse(
                userId, "Alice Doe", "alice@example.com", "+919876543210",
                Role.CUSTOMER, UserStatus.ACTIVE, false, false, null,
                Instant.now(), Instant.now()
        );
        when(userService.createUser(any(CreateUserRequest.class))).thenReturn(response);

        String body = """
                {
                  "fullName": "Alice Doe",
                  "email": "alice@example.com",
                  "phone": "+919876543210",
                  "password": "password123",
                  "role": "CUSTOMER"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/users/" + userId)))
                .andExpect(jsonPath("$.id").value(userId.toString()))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void createUserReturnsConsistentValidationError() throws Exception {
        String body = """
                {
                  "fullName": "",
                  "email": "not-an-email",
                  "password": "short",
                  "role": "CUSTOMER"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details.fullName").exists())
                .andExpect(jsonPath("$.details.email").exists())
                .andExpect(jsonPath("$.details.password").exists());
    }

    @Test
    void createUserReturns409OnDuplicateEmail() throws Exception {
        when(userService.createUser(any(CreateUserRequest.class)))
                .thenThrow(new EmailAlreadyExistsException("alice@example.com"));

        String body = """
                {
                  "fullName": "Alice Doe",
                  "email": "alice@example.com",
                  "password": "password123",
                  "role": "CUSTOMER"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    void getUserReturns404WhenNotFoundAnd400OnInvalidUuid() throws Exception {
        UUID missingId = UUID.randomUUID();
        when(userService.getUserById(missingId)).thenThrow(new UserNotFoundException(missingId));

        mockMvc.perform(get("/api/users/" + missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));

        mockMvc.perform(get("/api/users/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void addAddressRejectsOutOfRangeCoordinates() throws Exception {
        UUID userId = UUID.randomUUID();
        String body = """
                {
                  "label": "Home",
                  "addressLine1": "12 Main St",
                  "city": "Bengaluru",
                  "latitude": 95.0,
                  "longitude": 185.0
                }
                """;

        mockMvc.perform(post("/api/users/" + userId + "/addresses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.latitude").exists())
                .andExpect(jsonPath("$.details.longitude").exists());
    }
}
