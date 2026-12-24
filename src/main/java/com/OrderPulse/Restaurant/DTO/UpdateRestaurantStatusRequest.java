package com.OrderPulse.Restaurant.DTO;

import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateRestaurantStatusRequest(
        @NotNull(message = "Status is required")
        RestaurantStatus status
) {
}
