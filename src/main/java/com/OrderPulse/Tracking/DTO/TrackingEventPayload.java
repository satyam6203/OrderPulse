package com.OrderPulse.Tracking.DTO;

import com.OrderPulse.Order.Enums.OrderStatus;

import java.time.Instant;
import java.util.UUID;

public record TrackingEventPayload(
        String type,
        UUID orderId,
        OrderStatus status,
        UUID riderId,
        Double riderLatitude,
        Double riderLongitude,
        Integer etaMinutes,
        Instant estimatedDeliveryAt,
        Instant timestamp
) {
}
