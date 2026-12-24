package com.TomatoLive.Restaurant.DTO;

import com.TomatoLive.Restaurant.Enums.RestaurantStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateRestaurantStatusRequest(
        @NotNull(message = "Status is required")
        RestaurantStatus status
) {
}
