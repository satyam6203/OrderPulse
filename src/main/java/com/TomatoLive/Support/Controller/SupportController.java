package com.TomatoLive.Support.Controller;

import com.TomatoLive.Auth.DTO.AuthenticatedUser;
import com.TomatoLive.Order.Exception.OrderAccessDeniedException;
import com.TomatoLive.Support.DTO.SupportAskRequest;
import com.TomatoLive.Support.DTO.SupportAskResponse;
import com.TomatoLive.Support.Service.SupportService;
import com.TomatoLive.User.Exception.ApiErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/support")
@RequiredArgsConstructor
public class SupportController {

    private final SupportService supportService;

    @PostMapping("/ask")
    public ResponseEntity<SupportAskResponse> ask(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody SupportAskRequest request
    ) {
        return ResponseEntity.ok(supportService.ask(actor, request));
    }

    @ExceptionHandler(OrderAccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleDenied(OrderAccessDeniedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ApiErrorResponse(
                Instant.now(), 403, "Forbidden", "ACCESS_DENIED", ex.getMessage(), request.getRequestURI(), Map.of()
        ));
    }
}
