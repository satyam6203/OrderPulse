package com.OrderPulse.Ai.Controller;

import com.OrderPulse.Ai.DTO.AdminAiRequest;
import com.OrderPulse.Ai.DTO.AdminAiResponse;
import com.OrderPulse.Ai.DTO.AdminInsightsResponse;
import com.OrderPulse.Ai.DTO.DelayAnalysisResponse;
import com.OrderPulse.Ai.Entity.DelayReason;
import com.OrderPulse.Ai.Service.AiOperationsService;
import com.OrderPulse.Ai.Service.DelayAnalysisService;
import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/ai")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AiAdminController {

    private final AiOperationsService operationsService;
    private final DelayAnalysisService delayAnalysisService;

    @PostMapping("/ask")
    public ResponseEntity<AdminAiResponse> ask(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody AdminAiRequest request
    ) {
        return ResponseEntity.ok(operationsService.ask(actor, request));
    }

    @GetMapping("/delays")
    public ResponseEntity<Page<DelayAnalysisResponse>> listDelays(
            @RequestParam(required = false) DelayReason reason,
            @RequestParam(defaultValue = "true") boolean onlyDelayed,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(delayAnalysisService.listDelays(reason, onlyDelayed, pageable));
    }

    @GetMapping("/insights")
    public ResponseEntity<AdminInsightsResponse> getInsights() {
        return ResponseEntity.ok(operationsService.computeInsights());
    }

    @PostMapping("/analyze/{orderId}")
    public ResponseEntity<DelayAnalysisResponse> analyzeOrder(
            @PathVariable UUID orderId,
            @RequestParam(required = false) String eventRef
    ) {
        return ResponseEntity.ok(delayAnalysisService.analyzeOrder(orderId, eventRef));
    }
}
