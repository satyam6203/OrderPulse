package com.TomatoLive.Order.Events;

import com.TomatoLive.Order.Enums.OrderStatus;

import java.time.Instant;
import java.util.UUID;

public record OrderStatusChangedEvent(
        UUID orderId,
        OrderStatus fromStatus,
        OrderStatus toStatus,
        UUID riderId,
        Instant changedAt
) {
}
