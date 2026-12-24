package com.TomatoLive.Support.DTO;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SupportAskResponse(
        UUID orderId,
        String status,
        String delayReason,
        Integer etaMinutes,
        String answer,
        boolean grounded,
        List<ToolCallRecord> toolCalls
) {
    public record ToolCallRecord(
            String tool,
            Map<String, Object> result
    ) {
    }
}
