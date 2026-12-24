package com.OrderPulse.Ai.DTO;

import java.util.Map;

public record AdminAiResponse(
        String question,
        String answer,
        String source,
        boolean grounded,
        Map<String, Object> metrics
) {
}
