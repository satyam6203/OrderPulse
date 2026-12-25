package com.OrderPulse.Dispatch.DTO;

public record SurgeStatusResponse(
        double surgeMultiplier,
        boolean surgeActive,
        long waitingReadyOrders,
        int activeOnlineRiders,
        double effectiveInitialRadiusKm,
        long effectiveOfferTimeoutSeconds
) {
}
