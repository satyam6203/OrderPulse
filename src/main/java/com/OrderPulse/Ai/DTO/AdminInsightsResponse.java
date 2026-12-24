package com.OrderPulse.Ai.DTO;

import java.util.List;
import java.util.Map;

public record AdminInsightsResponse(
        long totalOrders,
        long currentlyDelayedOrders,
        long waitingForRiderAssignment,
        long delayedAnalysesToday,
        String mostCommonDelayReasonToday,
        Double averageDeliveryMinutes,
        Map<String, Long> delayReasonBreakdown,
        List<RestaurantDelayMetric> topDelayedRestaurants,
        List<DemandAreaMetric> highDemandAreas
) {
    public record RestaurantDelayMetric(
            String restaurantId,
            String restaurantName,
            long delayCount
    ) {
    }

    public record DemandAreaMetric(
            String city,
            long orderCount
    ) {
    }
}
