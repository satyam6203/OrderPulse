package com.OrderPulse.Payment.Service;

import com.OrderPulse.Order.Service.OrderService;
import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Payment.Models.PaymentEvent;
import com.OrderPulse.Payment.Repository.PaymentEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentWebhookService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final PaymentEventRepository paymentEventRepository;
    private final OrderService orderService;
    private final ObjectMapper objectMapper;
    private final AppProperties appProperties;

    public void verifySignature(String signatureHeader, String rawBody) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new InvalidWebhookSignatureException("Missing X-Signature header");
        }

        String timestampPart = null;
        String v1Part = null;
        for (String segment : signatureHeader.split(",")) {
            String trimmed = segment.trim();
            if (trimmed.startsWith("t=")) {
                timestampPart = trimmed.substring(2).trim();
            } else if (trimmed.startsWith("v1=")) {
                v1Part = trimmed.substring(3).trim();
            }
        }

        if (timestampPart == null || v1Part == null || v1Part.isEmpty()) {
            throw new InvalidWebhookSignatureException("Malformed X-Signature header");
        }

        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestampPart);
        } catch (NumberFormatException ex) {
            throw new InvalidWebhookSignatureException("Invalid webhook timestamp");
        }

        long nowSeconds = Instant.now().getEpochSecond();
        if (Math.abs(nowSeconds - timestampSeconds)
                > appProperties.getPayments().getWebhookToleranceSeconds()) {
            throw new InvalidWebhookSignatureException("Webhook timestamp outside tolerance window");
        }

        String signedPayload = timestampPart + "." + rawBody;
        String webhookSecret = appProperties.getPayments().getWebhookSecret();
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new IllegalStateException("app.payments.webhook-secret must be configured");
        }
        String expectedHex = computeHmacHex(webhookSecret, signedPayload);

        byte[] expectedBytes = expectedHex.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = v1Part.toLowerCase().getBytes(StandardCharsets.UTF_8);

        if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
            throw new InvalidWebhookSignatureException("Invalid webhook signature");
        }
    }

    @Transactional
    public Map<String, Object> processEvent(String rawBody) {
        JsonNode root = objectMapper.readTree(rawBody);
        String eventId = requiredText(root, "id");
        String eventType = requiredText(root, "type");
        JsonNode data = root.get("data");
        if (data == null || !data.isObject()) {
            throw new IllegalArgumentException("Webhook payload missing 'data' object");
        }

        UUID orderId = UUID.fromString(requiredText(data, "order_id"));
        BigDecimal amount = data.hasNonNull("amount") ? data.get("amount").decimalValue() : null;

        if ("payment.succeeded".equals(eventType) && amount == null) {
            throw new IllegalArgumentException("Webhook payload missing required field: data.amount");
        }

        if (paymentEventRepository.existsByProviderEventId(eventId)) {
            log.info("Ignoring duplicate payment webhook event {}", eventId);
            return Map.of("status", "duplicate", "event_id", eventId, "order_id", orderId.toString());
        }

        paymentEventRepository.saveAndFlush(PaymentEvent.builder()
                .providerEventId(eventId)
                .eventType(eventType)
                .orderId(orderId)
                .amount(amount)
                .build());

        if ("payment.succeeded".equals(eventType)) {
            orderService.markPaymentSucceeded(orderId, amount);
        } else if ("payment.failed".equals(eventType)) {
            orderService.markPaymentFailed(orderId);
        } else {
            log.debug("Received unhandled payment event type: {}", eventType);
        }

        return Map.of("status", "processed", "event_id", eventId, "order_id", orderId.toString(), "type", eventType);
    }

    public static String computeHmacHex(String secret, String message) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] sig = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(sig);
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", ex);
        }
    }

    private String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isString() || value.asString().isBlank()) {
            throw new IllegalArgumentException("Webhook payload missing required field: " + field);
        }
        return value.asString().trim();
    }

    public static class InvalidWebhookSignatureException extends RuntimeException {
        public InvalidWebhookSignatureException(String message) {
            super(message);
        }
    }
}
