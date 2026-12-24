package com.OrderPulse.Ai.DTO;

import java.util.UUID;

public record DelayAnalysisRequest(
        UUID orderId,
        String eventReference,
        String orderStatus,
        Long restaurantPreparationMinutes,
        Integer expectedPreparationMinutes,
        boolean riderAssigned,
        boolean locationUpdated,
        long pendingOfferCount,
        long elapsedMinutesSinceReady,
        long elapsedMinutesSincePickup,
        int expectedDeliveryMinutes,
        int activeWaitingOrders
) {
}
