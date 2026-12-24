package com.OrderPulse.Order.DTO;

import com.OrderPulse.Order.Enums.OrderStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateOrderStatusRequest(
        @NotNull(message = "Order status is required")
        OrderStatus status,

        @Size(max = 255, message = "Reason must be at most 255 characters")
        String reason
) {
}
