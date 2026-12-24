package com.OrderPulse.Order.Events;

import com.OrderPulse.Order.Enums.OrderStatus;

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
