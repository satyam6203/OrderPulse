package com.OrderPulse.Ai.DTO;

import com.OrderPulse.Ai.Entity.DelayAnalysis;
import com.OrderPulse.Ai.Entity.DelayReason;

import java.time.Instant;
import java.util.UUID;

public record DelayAnalysisResponse(
        UUID id,
        UUID orderId,
        String eventReference,
        String orderStatus,
        boolean delayDetected,
        DelayReason reason,
        double confidence,
        String explanation,
        String recommendedAction,
        String analysisSource,
        String verifiedFacts,
        Instant analyzedAt
) {
    public static DelayAnalysisResponse from(DelayAnalysis entity) {
        return new DelayAnalysisResponse(
                entity.getId(),
                entity.getOrderId(),
                entity.getEventReference(),
                entity.getOrderStatus(),
                entity.isDelayDetected(),
                entity.getReason(),
                entity.getConfidence(),
                entity.getExplanation(),
                entity.getRecommendedAction(),
                entity.getAnalysisSource(),
                entity.getVerifiedFacts(),
                entity.getAnalyzedAt()
        );
    }
}
