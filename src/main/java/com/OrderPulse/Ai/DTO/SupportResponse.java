package com.OrderPulse.Ai.DTO;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Response contract for POST /api/support/ask.
 * Includes both new Spring AI fields (orderStatus, eta, source) and existing
 * M7 fields (status, delayReason, etaMinutes, grounded, toolCalls) for full
 * backward compatibility.
 */
public record SupportResponse(
        UUID orderId,
        String answer,
        String orderStatus,
        String status,
        Integer eta,
        Integer etaMinutes,
        String delayReason,
        String source,
        boolean grounded,
        List<ToolCallRecord> toolCalls
) {
    public record ToolCallRecord(
            String tool,
            Map<String, Object> result
    ) {
    }
}
