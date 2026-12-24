package com.TomatoLive.Tracking.DTO;

import com.TomatoLive.Order.Enums.OrderStatus;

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
