package com.OrderPulse.Auth.Service;

import com.OrderPulse.Auth.Config.JwtProperties;
import com.OrderPulse.Auth.Exception.InvalidTokenException;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Models.User;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class JwtService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JwtProperties jwtProperties;
    private final ObjectMapper objectMapper;
    private final SecretKeySpec secretKey;

    public JwtService(JwtProperties jwtProperties, ObjectMapper objectMapper) {
        this.jwtProperties = jwtProperties;
        this.objectMapper = objectMapper;
        this.secretKey = new SecretKeySpec(
                jwtProperties.getSecret().getBytes(StandardCharsets.UTF_8),
                HMAC_ALGORITHM
        );
    }

    public IssuedAccessToken issueAccessToken(User user) {
        Instant now = Instant.now();
        long ttlSeconds = jwtProperties.getAccessTokenExpirationSeconds();
        Instant expiresAt = now.plusSeconds(ttlSeconds);
        String jti = UUID.randomUUID().toString();

        Map<String, Object> header = Map.of(
                "alg", "HS256",
                "typ", "JWT"
        );

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("iss", jwtProperties.getIssuer());
        payload.put("sub", user.getId().toString());
        payload.put("jti", jti);
        payload.put("email", user.getEmail());
        payload.put("role", user.getRole().name());
        payload.put("iat", now.getEpochSecond());
        payload.put("exp", expiresAt.getEpochSecond());

        String encodedHeader = encodeJson(header);
        String encodedPayload = encodeJson(payload);
        String signingInput = encodedHeader + "." + encodedPayload;
        String signature = URL_ENCODER.encodeToString(hmacSha256(signingInput));

        return new IssuedAccessToken(signingInput + "." + signature, jti, expiresAt, ttlSeconds);
    }

    public JwtClaims parseAndValidate(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("Access token is missing");
        }

        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new InvalidTokenException("Malformed access token");
        }

        Map<String, Object> header = decodeJson(parts[0], "Malformed access token header");
        if (!"HS256".equals(header.get("alg"))) {
            throw new InvalidTokenException("Unsupported token signing algorithm");
        }

        String signingInput = parts[0] + "." + parts[1];
        byte[] expectedSignature = hmacSha256(signingInput);
        byte[] actualSignature;
        try {
            actualSignature = URL_DECODER.decode(parts[2]);
        } catch (IllegalArgumentException ex) {
            throw new InvalidTokenException("Malformed access token signature");
        }

        if (!MessageDigest.isEqual(expectedSignature, actualSignature)) {
            throw new InvalidTokenException("Invalid access token signature");
        }

        Map<String, Object> payload = decodeJson(parts[1], "Malformed access token payload");

        String issuer = asRequiredString(payload, "iss");
        if (!jwtProperties.getIssuer().equals(issuer)) {
            throw new InvalidTokenException("Invalid access token issuer");
        }

        Instant expiresAt = Instant.ofEpochSecond(asRequiredLong(payload, "exp"));
        if (!expiresAt.isAfter(Instant.now())) {
            throw new InvalidTokenException("Access token has expired");
        }

        Instant issuedAt = Instant.ofEpochSecond(asRequiredLong(payload, "iat"));
        UUID userId;
        Role role;
        try {
            userId = UUID.fromString(asRequiredString(payload, "sub"));
            role = Role.valueOf(asRequiredString(payload, "role"));
        } catch (IllegalArgumentException ex) {
            throw new InvalidTokenException("Invalid access token claims");
        }

        return new JwtClaims(
                userId,
                asRequiredString(payload, "email"),
                role,
                asRequiredString(payload, "jti"),
                issuedAt,
                expiresAt
        );
    }

    private String encodeJson(Map<String, Object> value) {
        return URL_ENCODER.encodeToString(objectMapper.writeValueAsBytes(value));
    }

    private Map<String, Object> decodeJson(String encoded, String errorMessage) {
        try {
            byte[] bytes = URL_DECODER.decode(encoded);
            return objectMapper.readValue(bytes, MAP_TYPE);
        } catch (RuntimeException ex) {
            throw new InvalidTokenException(errorMessage);
        }
    }

    private byte[] hmacSha256(String input) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(secretKey);
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    private String asRequiredString(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (!(value instanceof String str) || str.isBlank()) {
            throw new InvalidTokenException("Missing or invalid token claim: " + key);
        }
        return str;
    }

    private long asRequiredLong(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value instanceof Number num) {
            return num.longValue();
        }
        throw new InvalidTokenException("Missing or invalid token claim: " + key);
    }

    public record IssuedAccessToken(
            String token,
            String jti,
            Instant expiresAt,
            long expiresInSeconds
    ) {
    }

    public record JwtClaims(
            UUID userId,
            String email,
            Role role,
            String jti,
            Instant issuedAt,
            Instant expiresAt
    ) {
    }
}
