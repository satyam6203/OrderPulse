package com.TomatoLive.Auth.DTO;

import com.TomatoLive.User.Dto.UserResponse;

public record AuthResponse(
        String tokenType,
        String accessToken,
        long accessTokenExpiresInSeconds,
        String refreshToken,
        long refreshTokenExpiresInSeconds,
        UserResponse user
) {
    public static AuthResponse bearer(
            String accessToken,
            long accessTokenExpiresInSeconds,
            String refreshToken,
            long refreshTokenExpiresInSeconds,
            UserResponse user
    ) {
        return new AuthResponse(
                "Bearer",
                accessToken,
                accessTokenExpiresInSeconds,
                refreshToken,
                refreshTokenExpiresInSeconds,
                user
        );
    }
}
