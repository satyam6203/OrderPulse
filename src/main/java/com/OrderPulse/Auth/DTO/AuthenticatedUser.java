package com.OrderPulse.Auth.DTO;

import com.OrderPulse.User.Enums.Role;

import java.time.Instant;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        Role role,
        String jti,
        Instant tokenExpiresAt
) {
}
