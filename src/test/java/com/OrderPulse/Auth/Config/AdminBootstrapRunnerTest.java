package com.OrderPulse.Auth.Config;

import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Repository.UserRepository;
import com.OrderPulse.User.Service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapRunnerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserService userService;

    @Test
    void createsAdminWhenConfiguredAndMissing() {
        AppProperties props = new AppProperties();
        props.getAdmin().setEmail("Admin@OrderPulse.test");
        props.getAdmin().setPassword("StrongPass123!");
        props.getAdmin().setFullName("Initial Admin");

        when(userRepository.existsByEmailIgnoreCase("admin@orderpulse.test")).thenReturn(false);
        when(userService.createUserEntity(any(), any(), any(), any(), any(), eq(false)))
                .thenReturn(User.builder().email("admin@orderpulse.test").role(Role.ADMIN).build());

        new AdminBootstrapRunner(props, userRepository, userService)
                .run(new DefaultApplicationArguments());

        verify(userService).createUserEntity(
                "Initial Admin",
                "admin@orderpulse.test",
                null,
                "StrongPass123!",
                Role.ADMIN,
                false
        );
    }

    @Test
    void skipsWhenEmailAlreadyExists() {
        AppProperties props = new AppProperties();
        props.getAdmin().setEmail("admin@orderpulse.test");
        props.getAdmin().setPassword("StrongPass123!");

        when(userRepository.existsByEmailIgnoreCase("admin@orderpulse.test")).thenReturn(true);

        new AdminBootstrapRunner(props, userRepository, userService)
                .run(new DefaultApplicationArguments());

        verify(userService, never()).createUserEntity(any(), any(), any(), any(), any(), eq(false));
    }

    @Test
    void skipsWhenEnvVarsBlankOrPasswordTooShort() {
        AppProperties blank = new AppProperties();
        new AdminBootstrapRunner(blank, userRepository, userService)
                .run(new DefaultApplicationArguments());

        AppProperties weak = new AppProperties();
        weak.getAdmin().setEmail("admin@orderpulse.test");
        weak.getAdmin().setPassword("short");
        new AdminBootstrapRunner(weak, userRepository, userService)
                .run(new DefaultApplicationArguments());

        verify(userService, never()).createUserEntity(any(), any(), any(), any(), any(), eq(false));
    }
}
