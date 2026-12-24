package com.TomatoLive.Auth.Service;

import com.TomatoLive.Auth.Config.JwtProperties;
import com.TomatoLive.Auth.Exception.InvalidTokenException;
import com.TomatoLive.User.Enums.Role;
import com.TomatoLive.User.Enums.UserStatus;
import com.TomatoLive.User.Models.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private static final String SECRET = "super-secret-jwt-key-that-is-well-over-32-bytes-long";

    private JwtProperties properties;
    private JwtService jwtService;
    private User user;

    @BeforeEach
    void setUp() {
        properties = new JwtProperties();
        properties.setSecret(SECRET);
        properties.setIssuer("tomatolive-test");
        properties.setAccessTokenExpirationSeconds(900);
        jwtService = new JwtService(properties, new ObjectMapper());

        user = User.builder()
                .id(UUID.randomUUID())
                .fullName("Alice")
                .email("alice@example.com")
                .passwordHash("hashed")
                .role(Role.RIDER)
                .status(UserStatus.ACTIVE)
                .build();
    }

    @Test
    void issuesAndValidatesHs256Jwt() {
        JwtService.IssuedAccessToken issued = jwtService.issueAccessToken(user);
        assertEquals(3, issued.token().split("\\.").length);
        assertNotNull(issued.jti());

        JwtService.JwtClaims claims = jwtService.parseAndValidate(issued.token());
        assertEquals(user.getId(), claims.userId());
        assertEquals(Role.RIDER, claims.role());
        assertEquals(issued.jti(), claims.jti());
        assertTrue(claims.expiresAt().isAfter(Instant.now()));

        String payload = new String(Base64.getUrlDecoder().decode(issued.token().split("\\.")[1]), StandardCharsets.UTF_8);
        assertTrue(!payload.contains("email") && !payload.contains(user.getEmail()));
    }

    @Test
    void rejectsTamperedToken() {
        String token = jwtService.issueAccessToken(user).token();
        String[] parts = token.split("\\.");
        String tamperedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                        .replace("RIDER", "ADMIN")
                        .getBytes(StandardCharsets.UTF_8));
        String tampered = parts[0] + "." + tamperedPayload + "." + parts[2];

        assertThrows(InvalidTokenException.class, () -> jwtService.parseAndValidate(tampered));
    }

    @Test
    void rejectsExpiredToken() {
        JwtProperties shortLived = new JwtProperties();
        shortLived.setSecret(SECRET);
        shortLived.setIssuer("tomatolive-test");
        shortLived.setAccessTokenExpirationSeconds(-5);
        JwtService expiredJwtService = new JwtService(shortLived, new ObjectMapper());

        String expiredToken = expiredJwtService.issueAccessToken(user).token();
        assertThrows(InvalidTokenException.class, () -> jwtService.parseAndValidate(expiredToken));
    }

    @Test
    void rejectsWrongIssuer() {
        JwtProperties otherIssuer = new JwtProperties();
        otherIssuer.setSecret(SECRET);
        otherIssuer.setIssuer("other-app");
        JwtService otherService = new JwtService(otherIssuer, new ObjectMapper());

        String token = otherService.issueAccessToken(user).token();
        assertThrows(InvalidTokenException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsAlgNoneToken() {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"iss\":\"tomatolive-test\"}".getBytes(StandardCharsets.UTF_8));
        String unsigned = header + "." + payload + ".";

        assertThrows(InvalidTokenException.class, () -> jwtService.parseAndValidate(unsigned));
    }

    @Test
    void rejectsShortJwtSecret() {
        JwtProperties weak = new JwtProperties();
        assertThrows(IllegalArgumentException.class, () -> weak.setSecret("too-short"));
    }
}
