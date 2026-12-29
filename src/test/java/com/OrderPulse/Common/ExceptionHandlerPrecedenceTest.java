package com.OrderPulse.Common;

import com.OrderPulse.Ai.Controller.AiExceptionHandler;
import com.OrderPulse.Auth.Controller.AuthController;
import com.OrderPulse.Auth.Exception.AuthExceptionHandler;
import com.OrderPulse.Auth.Exception.ForbiddenOperationException;
import com.OrderPulse.Auth.Service.AuthService;
import com.OrderPulse.Order.Exception.OrderExceptionHandler;
import com.OrderPulse.Restaurant.Exception.RestaurantExceptionHandler;
import com.OrderPulse.Rider.Exception.RiderExceptionHandler;
import com.OrderPulse.User.Exception.UserExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExceptionHandlerPrecedenceTest {

    @Test
    void allModuleHandlersHaveHigherPrecedenceThanGlobalHandler() {
        Order globalOrder = GlobalExceptionHandler.class.getAnnotation(Order.class);
        assertThat(globalOrder).isNotNull();

        List<Class<?>> moduleHandlers = List.of(
                AiExceptionHandler.class,
                AuthExceptionHandler.class,
                OrderExceptionHandler.class,
                RestaurantExceptionHandler.class,
                RiderExceptionHandler.class,
                UserExceptionHandler.class
        );

        for (Class<?> handler : moduleHandlers) {
            Order order = handler.getAnnotation(Order.class);
            assertThat(order)
                    .as("%s must declare @Order with higher precedence than GlobalExceptionHandler", handler.getSimpleName())
                    .isNotNull();
            assertThat(order.value())
                    .as("%s precedence must be strictly less than GlobalExceptionHandler", handler.getSimpleName())
                    .isLessThan(globalOrder.value());
        }
    }

    @Test
    void authForbiddenExceptionReturns403EvenWhenGlobalHandlerIsRegisteredFirst() throws Exception {
        AuthService authService = mock(AuthService.class);
        when(authService.register(any(), any(), any()))
                .thenThrow(new ForbiddenOperationException("Self-registration as ADMIN is not allowed"));

        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler(), new AuthExceptionHandler())
                .build();

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Evil User",
                                  "email": "evil@orderpulse.test",
                                  "password": "Password123!",
                                  "role": "ADMIN"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unhandledExceptionStillFallsThroughToGlobalHandler() throws Exception {
        AuthService authService = mock(AuthService.class);
        when(authService.register(any(), any(), any()))
                .thenThrow(new IllegalStateException("boom"));

        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler(), new AuthExceptionHandler())
                .build();

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Test User",
                                  "email": "test@orderpulse.test",
                                  "password": "Password123!",
                                  "role": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }
}
