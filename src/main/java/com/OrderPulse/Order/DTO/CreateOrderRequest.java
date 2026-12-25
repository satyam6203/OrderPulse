package com.OrderPulse.Order.DTO;

import com.fasterxml.jackson.annotation.JsonAlias;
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
        @JsonAlias("restaurant_id")
        UUID restaurantId,

        @NotEmpty(message = "At least one item is required")
        List<@Valid OrderItemRequest> items,

        @JsonAlias("delivery_address_id")
        UUID deliveryAddressId,

        @Size(max = 500, message = "Delivery address must be at most 500 characters")
        @JsonAlias("delivery_address")
        String deliveryAddress,

        @DecimalMin(value = "-90.0", message = "Delivery latitude must be >= -90.0")
        @DecimalMax(value = "90.0", message = "Delivery latitude must be <= 90.0")
        @JsonAlias("delivery_latitude")
        Double deliveryLatitude,

        @DecimalMin(value = "-180.0", message = "Delivery longitude must be >= -180.0")
        @DecimalMax(value = "180.0", message = "Delivery longitude must be <= 180.0")
        @JsonAlias("delivery_longitude")
        Double deliveryLongitude,

        @Size(max = 500, message = "Notes must be at most 500 characters")
        String notes
) {
}
