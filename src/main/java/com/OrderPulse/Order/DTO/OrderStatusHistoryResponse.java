package com.OrderPulse.Order.DTO;

import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.OrderStatusHistory;
import com.OrderPulse.User.Enums.Role;

import java.time.Instant;
import java.util.UUID;

public record OrderStatusHistoryResponse(
        UUID id,
        OrderStatus fromStatus,
        OrderStatus toStatus,
        UUID changedBy,
        Role changedByRole,
        String reason,
        Instant changedAt
) {
    public static OrderStatusHistoryResponse from(OrderStatusHistory history) {
        return new OrderStatusHistoryResponse(
                history.getId(),
                history.getFromStatus(),
                history.getToStatus(),
                history.getChangedBy(),
                history.getChangedByRole(),
                history.getReason(),
                history.getChangedAt()
        );
    }
}
