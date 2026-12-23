package com.OrderPulse.Auth.Service;

import com.OrderPulse.Auth.Config.JwtProperties;
import com.OrderPulse.Auth.DTO.AuthResponse;
import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Auth.DTO.ChangePasswordRequest;
import com.OrderPulse.Auth.DTO.LoginRequest;
import com.OrderPulse.Auth.DTO.RefreshTokenRequest;
import com.OrderPulse.Auth.DTO.RegisterRequest;
import com.OrderPulse.Auth.Enums.AuthEventType;
import com.OrderPulse.Auth.Exception.AccountDisabledException;
import com.OrderPulse.Auth.Exception.ForbiddenOperationException;
import com.OrderPulse.Auth.Exception.InvalidCredentialsException;
import com.OrderPulse.Auth.Exception.InvalidTokenException;
import com.OrderPulse.Auth.Models.RefreshToken;
import com.OrderPulse.Auth.Models.RevokedAccessToken;
import com.OrderPulse.Auth.Repository.RefreshTokenRepository;
import com.OrderPulse.Auth.Repository.RevokedAccessTokenRepository;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Exception.UserNotFoundException;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Repository.UserRepository;
import com.OrderPulse.User.Service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserService userService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private RevokedAccessTokenRepository revokedAccessTokenRepository;
    @Mock
    private JwtService jwtService;
    @Mock
    private JwtProperties jwtProperties;
    @Mock
    private AuthAuditService authAuditService;
    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AuthService authService;

    private User activeUser;

    @BeforeEach
    void setUp() {
        activeUser = User.builder()
                .id(UUID.randomUUID())
                .fullName("Alice")
                .email("alice@example.com")
                .passwordHash("hashed")
                .role(Role.CUSTOMER)
                .status(UserStatus.ACTIVE)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        lenient().when(jwtProperties.getRefreshTokenExpirationSeconds()).thenReturn(604800L);
        lenient().when(jwtService.issueAccessToken(any(User.class))).thenReturn(
                new JwtService.IssuedAccessToken("access.jwt.token", "jti-123", Instant.now().plusSeconds(900), 900L)
        );
    }

    @Test
    void registerDefaultsToCustomerAndIssuesTokens() {
        RegisterRequest req = new RegisterRequest("Alice", "alice@example.com", null, "password123", null);
        when(userService.createUserEntity("Alice", "alice@example.com", null, "password123", Role.CUSTOMER, false))
                .thenReturn(activeUser);

        AuthResponse response = authService.register(req, "127.0.0.1", "JUnit");

        assertEquals("Bearer", response.tokenType());
        assertEquals("access.jwt.token", response.accessToken());
        assertNotNull(response.refreshToken());
        verify(refreshTokenRepository).save(any(RefreshToken.class));
        verify(authAuditService).record(eq(activeUser), eq("alice@example.com"), eq(AuthEventType.REGISTER), eq(true), eq(null), eq("127.0.0.1"), eq("JUnit"));
    }

    @Test
    void registerRejectsAdminSelfRegistration() {
        RegisterRequest req = new RegisterRequest("Mallory", "m@example.com", null, "password123", Role.ADMIN);

        assertThrows(ForbiddenOperationException.class, () -> authService.register(req, "127.0.0.1", "JUnit"));
        verify(userService, never()).createUserEntity(any(), any(), any(), any(), any(), eq(false));
    }

    @Test
    void loginSucceedsForActiveUser() {
        when(userService.getUserEntityByEmail("alice@example.com")).thenReturn(activeUser);
        when(passwordEncoder.matches("password123", "hashed")).thenReturn(true);

        AuthResponse response = authService.login(new LoginRequest("Alice@Example.com ", "password123"), "127.0.0.1", "JUnit");

        assertEquals("access.jwt.token", response.accessToken());
        verify(userService).recordLogin(activeUser.getId());
        verify(authAuditService).record(eq(activeUser), eq("alice@example.com"), eq(AuthEventType.LOGIN_SUCCESS), eq(true), eq(null), eq("127.0.0.1"), eq("JUnit"));
    }

    @Test
    void loginRejectsWrongPasswordAndUnknownEmail() {
        when(userService.getUserEntityByEmail("unknown@example.com"))
                .thenThrow(new UserNotFoundException("not found"));
        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("unknown@example.com", "pw"), "127.0.0.1", "JUnit"));
        verify(authAuditService).record(eq(null), eq("unknown@example.com"), eq(AuthEventType.LOGIN_FAILED), eq(false), eq("Unknown email"), eq("127.0.0.1"), eq("JUnit"));

        when(userService.getUserEntityByEmail("alice@example.com")).thenReturn(activeUser);
        when(passwordEncoder.matches("wrong", "hashed")).thenReturn(false);
        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("alice@example.com", "wrong"), "127.0.0.1", "JUnit"));
        verify(authAuditService).record(eq(activeUser), eq("alice@example.com"), eq(AuthEventType.LOGIN_FAILED), eq(false), eq("Invalid password"), eq("127.0.0.1"), eq("JUnit"));
    }

    @Test
    void loginRejectsSuspendedUser() {
        activeUser.setStatus(UserStatus.SUSPENDED);
        when(userService.getUserEntityByEmail("alice@example.com")).thenReturn(activeUser);
        when(passwordEncoder.matches("password123", "hashed")).thenReturn(true);

        assertThrows(AccountDisabledException.class,
                () -> authService.login(new LoginRequest("alice@example.com", "password123"), "127.0.0.1", "JUnit"));
    }

    @Test
    void refreshRotatesToken() {
        String rawOld = "old-refresh-token";
        RefreshToken existing = RefreshToken.builder()
                .id(UUID.randomUUID())
                .user(activeUser)
                .tokenHash(TokenHasher.sha256Hex(rawOld))
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        when(refreshTokenRepository.findByTokenHash(TokenHasher.sha256Hex(rawOld)))
                .thenReturn(Optional.of(existing));

        AuthResponse response = authService.refresh(new RefreshTokenRequest(rawOld), "127.0.0.1", "JUnit");

        assertTrue(existing.isRevoked());
        assertEquals("ROTATED", existing.getRevokedReason());
        assertNotNull(existing.getReplacedByTokenHash());
        assertNotEquals(rawOld, response.refreshToken());
        assertEquals(existing.getReplacedByTokenHash(), TokenHasher.sha256Hex(response.refreshToken()));
        verify(authAuditService).record(eq(activeUser), eq("alice@example.com"), eq(AuthEventType.TOKEN_REFRESHED), eq(true), eq(null), eq("127.0.0.1"), eq("JUnit"));
    }

    @Test
    void refreshDetectsRevokedTokenReuseAndRevokesAllUserTokens() {
        String rawReused = "reused-token";
        RefreshToken revoked = RefreshToken.builder()
                .id(UUID.randomUUID())
                .user(activeUser)
                .tokenHash(TokenHasher.sha256Hex(rawReused))
                .expiresAt(Instant.now().plusSeconds(3600))
                .revokedAt(Instant.now().minusSeconds(60))
                .revokedReason("ROTATED")
                .build();
        when(refreshTokenRepository.findByTokenHash(TokenHasher.sha256Hex(rawReused)))
                .thenReturn(Optional.of(revoked));

        assertThrows(InvalidTokenException.class,
                () -> authService.refresh(new RefreshTokenRequest(rawReused), "127.0.0.1", "JUnit"));

        verify(refreshTokenRepository).revokeAllActiveByUserId(eq(activeUser.getId()), any(Instant.class), eq("REUSE_DETECTED"));
        verify(authAuditService).record(eq(activeUser), eq("alice@example.com"), eq(AuthEventType.TOKEN_REVOKED), eq(false), eq("Refresh token reuse detected"), eq("127.0.0.1"), eq("JUnit"));
    }

    @Test
    void logoutRevokesRefreshAndAccessToken() {
        String rawRefresh = "logout-refresh";
        RefreshToken stored = RefreshToken.builder()
                .id(UUID.randomUUID())
                .user(activeUser)
                .tokenHash(TokenHasher.sha256Hex(rawRefresh))
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        AuthenticatedUser current = new AuthenticatedUser(
                activeUser.getId(), activeUser.getEmail(), Role.CUSTOMER, "jti-abc", Instant.now().plusSeconds(600)
        );

        when(refreshTokenRepository.findByTokenHash(TokenHasher.sha256Hex(rawRefresh)))
                .thenReturn(Optional.of(stored));
        when(revokedAccessTokenRepository.existsByJti("jti-abc")).thenReturn(false);

        authService.logout(current, rawRefresh, "127.0.0.1", "JUnit");

        assertTrue(stored.isRevoked());
        assertEquals("LOGOUT", stored.getRevokedReason());
        ArgumentCaptor<RevokedAccessToken> revokedCaptor = ArgumentCaptor.forClass(RevokedAccessToken.class);
        verify(revokedAccessTokenRepository).save(revokedCaptor.capture());
        assertEquals("jti-abc", revokedCaptor.getValue().getJti());
    }

    @Test
    void changePasswordUpdatesHashAndRevokesSessions() {
        AuthenticatedUser current = new AuthenticatedUser(
                activeUser.getId(), activeUser.getEmail(), Role.CUSTOMER, "jti-xyz", Instant.now().plusSeconds(600)
        );
        when(userService.getUserEntityById(activeUser.getId())).thenReturn(activeUser);
        when(passwordEncoder.matches("oldPass123", "hashed")).thenReturn(true);
        when(passwordEncoder.matches("newPass456", "hashed")).thenReturn(false);
        when(passwordEncoder.encode("newPass456")).thenReturn("new-hashed");
        when(revokedAccessTokenRepository.existsByJti("jti-xyz")).thenReturn(false);

        authService.changePassword(current, new ChangePasswordRequest("oldPass123", "newPass456"), "127.0.0.1", "JUnit");

        assertEquals("new-hashed", activeUser.getPasswordHash());
        verify(userRepository).save(activeUser);
        verify(refreshTokenRepository).revokeAllActiveByUserId(eq(activeUser.getId()), any(Instant.class), eq("PASSWORD_CHANGED"));
        verify(revokedAccessTokenRepository).save(any(RevokedAccessToken.class));
        verify(authAuditService).record(eq(activeUser), eq("alice@example.com"), eq(AuthEventType.PASSWORD_CHANGED), eq(true), eq(null), eq("127.0.0.1"), eq("JUnit"));
    }
}
