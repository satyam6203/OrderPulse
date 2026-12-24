package com.TomatoLive.Auth.DTO;

import com.TomatoLive.User.Enums.Role;

import java.time.Instant;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        Role role,
        String jti,
        Instant tokenExpiresAt
) {
}
