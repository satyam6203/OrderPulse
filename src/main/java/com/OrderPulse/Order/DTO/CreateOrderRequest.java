package com.OrderPulse.Order.DTO;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull(message = "Restaurant id is required")
        UUID restaurantId,

        @NotEmpty(message = "At least one item is required")
        @Valid
        List<OrderItemRequest> items,

        UUID deliveryAddressId,

        @Size(max = 500, message = "Delivery address must be at most 500 characters")
        String deliveryAddress,

        @DecimalMin(value = "-90.0", message = "Delivery latitude must be >= -90.0")
        @DecimalMax(value = "90.0", message = "Delivery latitude must be <= 90.0")
        Double deliveryLatitude,

        @DecimalMin(value = "-180.0", message = "Delivery longitude must be >= -180.0")
        @DecimalMax(value = "180.0", message = "Delivery longitude must be <= 180.0")
        Double deliveryLongitude,

        @Size(max = 500, message = "Notes must be at most 500 characters")
        String notes
) {
}
