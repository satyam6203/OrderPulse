package com.OrderPulse.Payment.Controller;

import com.OrderPulse.Order.Exception.InvalidOrderRequestException;
import com.OrderPulse.Payment.Service.PaymentWebhookService;
import com.OrderPulse.User.Exception.ApiErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentWebhookController {

    private final PaymentWebhookService paymentWebhookService;

    @PostMapping("/webhook")
    public ResponseEntity<?> handleWebhook(
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestBody byte[] rawBodyBytes,
            HttpServletRequest request
    ) {
        String rawBody = new String(rawBodyBytes, StandardCharsets.UTF_8);

        try {
            paymentWebhookService.verifySignature(signature, rawBody);
            Map<String, Object> result = paymentWebhookService.processEvent(rawBody);
            return ResponseEntity.ok(result);
        } catch (PaymentWebhookService.InvalidWebhookSignatureException ex) {
            return error(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", ex.getMessage(), request);
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.ok(Map.of("status", "duplicate"));
        } catch (IllegalArgumentException | InvalidOrderRequestException ex) {
            return error(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK_PAYLOAD", ex.getMessage(), request);
        }
    }

    private ResponseEntity<ApiErrorResponse> error(
            HttpStatus status,
            String code,
            String message,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(status).body(new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                request.getRequestURI(),
                Map.of()
        ));
    }
}
