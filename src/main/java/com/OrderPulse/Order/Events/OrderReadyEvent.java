package com.OrderPulse.Order.Events;

import java.time.Instant;
import java.util.UUID;

public record OrderReadyEvent(
        UUID orderId,
        UUID restaurantId,
        double pickupLatitude,
        double pickupLongitude,
        Instant readyAt
) {
}
