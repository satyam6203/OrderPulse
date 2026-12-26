package com.OrderPulse.Auth.Config;

import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Repository.UserRepository;
import com.OrderPulse.User.Service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Safely seeds the initial ADMIN account from ADMIN_EMAIL and ADMIN_PASSWORD
 * when both are configured and the account does not already exist.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final int MIN_ADMIN_PASSWORD_LENGTH = 8;

    private final AppProperties appProperties;
    private final UserRepository userRepository;
    private final UserService userService;

    @Override
    public void run(ApplicationArguments args) {
        String email = appProperties.getAdmin().getEmail();
        String password = appProperties.getAdmin().getPassword();

        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (password.length() < MIN_ADMIN_PASSWORD_LENGTH) {
            log.warn("Skipping admin bootstrap: ADMIN_PASSWORD must be at least {} characters", MIN_ADMIN_PASSWORD_LENGTH);
            return;
        }

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.info("Admin bootstrap account {} already exists; skipping", normalizedEmail);
            return;
        }

        String fullName = appProperties.getAdmin().getFullName();
        if (fullName == null || fullName.isBlank()) {
            fullName = "System Admin";
        }

        userService.createUserEntity(fullName.trim(), normalizedEmail, null, password, Role.ADMIN, false);
        log.info("Bootstrapped initial ADMIN account for {}", normalizedEmail);
    }
}
