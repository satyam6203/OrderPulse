package com.OrderPulse.Auth.Service;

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
import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.User.Dto.UserResponse;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Exception.InvalidUserRequestException;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Repository.UserRepository;
import com.OrderPulse.User.Service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserService userService;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RevokedAccessTokenRepository revokedAccessTokenRepository;
    private final JwtService jwtService;
    private final AppProperties appProperties;
    private final AuthAuditService authAuditService;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public AuthResponse register(RegisterRequest request, String ipAddress, String userAgent) {
        Role role = request.role() != null ? request.role() : Role.CUSTOMER;
        if (role == Role.ADMIN) {
            throw new ForbiddenOperationException("Self-registration as ADMIN is not allowed");
        }

        User user = userService.createUserEntity(
                request.fullName(),
                request.email(),
                request.phone(),
                request.password(),
                role,
                false
        );

        AuthResponse response = issueTokenPair(user, ipAddress, userAgent);
        authAuditService.recordInCurrentTransaction(user, user.getEmail(), AuthEventType.REGISTER, true, null, ipAddress, userAgent);
        return response;
    }

    @Transactional(noRollbackFor = {InvalidCredentialsException.class, AccountDisabledException.class})
    public AuthResponse login(LoginRequest request, String ipAddress, String userAgent) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user == null) {
            authAuditService.record(
                    null, normalizedEmail, AuthEventType.LOGIN_FAILED, false,
                    "Unknown email", ipAddress, userAgent
            );
            throw new InvalidCredentialsException("Invalid email or password");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            authAuditService.record(
                    user, normalizedEmail, AuthEventType.LOGIN_FAILED, false,
                    "Invalid password", ipAddress, userAgent
            );
            throw new InvalidCredentialsException("Invalid email or password");
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            authAuditService.record(
                    user, normalizedEmail, AuthEventType.LOGIN_FAILED, false,
                    "Account status: " + user.getStatus(), ipAddress, userAgent
            );
            throw new AccountDisabledException("Account is " + user.getStatus().name().toLowerCase(Locale.ROOT));
        }

        userService.recordLogin(user.getId());
        AuthResponse response = issueTokenPair(user, ipAddress, userAgent);
        authAuditService.record(user, user.getEmail(), AuthEventType.LOGIN_SUCCESS, true, null, ipAddress, userAgent);
        return response;
    }

    @Transactional(noRollbackFor = {InvalidTokenException.class, AccountDisabledException.class})
    public AuthResponse refresh(RefreshTokenRequest request, String ipAddress, String userAgent) {
        Instant now = Instant.now();
        String tokenHash = TokenHasher.sha256Hex(request.refreshToken());

        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidTokenException("Invalid refresh token"));

        User user = existing.getUser();

        if (existing.isRevoked()) {
            refreshTokenRepository.revokeAllActiveByUserId(user.getId(), now, "REUSE_DETECTED");
            authAuditService.record(
                    user, user.getEmail(), AuthEventType.TOKEN_REVOKED, false,
                    "Refresh token reuse detected", ipAddress, userAgent
            );
            throw new InvalidTokenException("Refresh token has been revoked");
        }

        if (existing.isExpired(now)) {
            existing.revoke(now, "EXPIRED");
            refreshTokenRepository.save(existing);
            throw new InvalidTokenException("Refresh token has expired");
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            existing.revoke(now, "ACCOUNT_" + user.getStatus().name());
            refreshTokenRepository.save(existing);
            throw new AccountDisabledException("Account is " + user.getStatus().name().toLowerCase(Locale.ROOT));
        }

        String newRawRefresh = TokenHasher.generateOpaqueToken();
        String newRefreshHash = TokenHasher.sha256Hex(newRawRefresh);
        long refreshTtlSeconds = appProperties.getJwt().getRefreshTokenExpirationSeconds();

        existing.revoke(now, "ROTATED");
        existing.setReplacedByTokenHash(newRefreshHash);
        refreshTokenRepository.save(existing);

        RefreshToken nextToken = RefreshToken.builder()
                .user(user)
                .tokenHash(newRefreshHash)
                .expiresAt(now.plusSeconds(refreshTtlSeconds))
                .deviceInfo(truncate(userAgent, 255))
                .ipAddress(truncate(ipAddress, 45))
                .build();
        refreshTokenRepository.save(nextToken);

        JwtService.IssuedAccessToken accessToken = jwtService.issueAccessToken(user);
        authAuditService.record(user, user.getEmail(), AuthEventType.TOKEN_REFRESHED, true, null, ipAddress, userAgent);

        return AuthResponse.bearer(
                accessToken.token(),
                accessToken.expiresInSeconds(),
                newRawRefresh,
                refreshTtlSeconds,
                UserResponse.from(user)
        );
    }

    @Transactional
    public void logout(
            AuthenticatedUser currentUser,
            String rawRefreshToken,
            String ipAddress,
            String userAgent
    ) {
        Instant now = Instant.now();
        User user = null;

        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            String tokenHash = TokenHasher.sha256Hex(rawRefreshToken);
            RefreshToken token = refreshTokenRepository.findByTokenHash(tokenHash).orElse(null);
            if (token != null) {
                user = token.getUser();
                if (!token.isRevoked()) {
                    token.revoke(now, "LOGOUT");
                    refreshTokenRepository.save(token);
                }
            }
        }

        if (currentUser != null) {
            user = user != null ? user : userService.getUserEntityById(currentUser.userId());
            revokeAccessTokenIfNeeded(currentUser, user, "LOGOUT");
        }

        if (user != null) {
            authAuditService.record(user, user.getEmail(), AuthEventType.LOGOUT, true, null, ipAddress, userAgent);
        }
    }

    @Transactional
    public void changePassword(
            AuthenticatedUser currentUser,
            ChangePasswordRequest request,
            String ipAddress,
            String userAgent
    ) {
        User user = userService.getUserEntityById(currentUser.userId());

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new InvalidUserRequestException("New password must be different from current password");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);

        refreshTokenRepository.revokeAllActiveByUserId(user.getId(), Instant.now(), "PASSWORD_CHANGED");
        revokeAccessTokenIfNeeded(currentUser, user, "PASSWORD_CHANGED");

        authAuditService.record(
                user, user.getEmail(), AuthEventType.PASSWORD_CHANGED, true, null, ipAddress, userAgent
        );
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(UUID userId) {
        return userService.getUserById(userId);
    }

    @Transactional
    public String issueEvalToken(User user) {
        JwtService.IssuedAccessToken accessToken = jwtService.issueAccessToken(user);
        authAuditService.recordInCurrentTransaction(
                user, user.getEmail(), AuthEventType.EVAL_ACTOR_CREATED, true, null, null, "eval"
        );
        return accessToken.token();
    }

    public String issueEvalAccessTokenFast(User user) {
        return jwtService.issueAccessToken(user).token();
    }

    private AuthResponse issueTokenPair(User user, String ipAddress, String userAgent) {
        JwtService.IssuedAccessToken accessToken = jwtService.issueAccessToken(user);
        String rawRefreshToken = TokenHasher.generateOpaqueToken();
        long refreshTtlSeconds = appProperties.getJwt().getRefreshTokenExpirationSeconds();

        RefreshToken refreshToken = RefreshToken.builder()
                .user(user)
                .tokenHash(TokenHasher.sha256Hex(rawRefreshToken))
                .expiresAt(Instant.now().plusSeconds(refreshTtlSeconds))
                .deviceInfo(truncate(userAgent, 255))
                .ipAddress(truncate(ipAddress, 45))
                .build();
        refreshTokenRepository.save(refreshToken);

        return AuthResponse.bearer(
                accessToken.token(),
                accessToken.expiresInSeconds(),
                rawRefreshToken,
                refreshTtlSeconds,
                UserResponse.from(user)
        );
    }

    private void revokeAccessTokenIfNeeded(AuthenticatedUser currentUser, User user, String reason) {
        if (currentUser.jti() != null && !revokedAccessTokenRepository.existsByJti(currentUser.jti())) {
            RevokedAccessToken revoked = RevokedAccessToken.builder()
                    .jti(currentUser.jti())
                    .user(user)
                    .reason(reason)
                    .expiresAt(currentUser.tokenExpiresAt())
                    .build();
            revokedAccessTokenRepository.save(revoked);
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
