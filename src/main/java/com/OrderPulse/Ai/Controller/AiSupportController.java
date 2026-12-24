package com.OrderPulse.Ai.Controller;

import com.OrderPulse.Ai.DTO.SupportHistoryItem;
import com.OrderPulse.Ai.DTO.SupportRequest;
import com.OrderPulse.Ai.DTO.SupportResponse;
import com.OrderPulse.Ai.Service.AiSupportService;
import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/support")
@RequiredArgsConstructor
public class AiSupportController {

    private final AiSupportService aiSupportService;

    @PostMapping("/ask")
    public ResponseEntity<SupportResponse> ask(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody SupportRequest request
    ) {
        return ResponseEntity.ok(aiSupportService.ask(actor, request));
    }

    @GetMapping("/history")
    public ResponseEntity<Page<SupportHistoryItem>> history(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(required = false) UUID orderId,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(aiSupportService.getHistory(actor, orderId, pageable));
    }
}
