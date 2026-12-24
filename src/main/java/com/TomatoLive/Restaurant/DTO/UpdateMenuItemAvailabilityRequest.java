package com.TomatoLive.Restaurant.DTO;

import jakarta.validation.constraints.NotNull;

public record UpdateMenuItemAvailabilityRequest(
        @NotNull(message = "Availability flag is required")
        Boolean available
) {
}
