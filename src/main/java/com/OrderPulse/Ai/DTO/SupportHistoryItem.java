package com.OrderPulse.Ai.DTO;

import com.OrderPulse.Ai.Entity.SupportConversationEntry;

import java.time.Instant;
import java.util.UUID;

public record SupportHistoryItem(
        UUID id,
        UUID orderId,
        String question,
        String answer,
        String orderStatus,
        Integer etaMinutes,
        String source,
        Instant createdAt
) {
    public static SupportHistoryItem from(SupportConversationEntry entry) {
        return new SupportHistoryItem(
                entry.getId(),
                entry.getOrderId(),
                entry.getQuestion(),
                entry.getAnswer(),
                entry.getOrderStatus(),
                entry.getEtaMinutes(),
                entry.getSource(),
                entry.getCreatedAt()
        );
    }
}
