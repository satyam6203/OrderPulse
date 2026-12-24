package com.OrderPulse.Restaurant.DTO;

import com.OrderPulse.Restaurant.Models.MenuItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record MenuItemResponse(
        UUID id,
        UUID restaurantId,
        String name,
        String description,
        String category,
        BigDecimal price,
        boolean available,
        boolean veg,
        Integer prepTimeMinutes,
        Instant createdAt,
        Instant updatedAt
) {
    public static MenuItemResponse from(MenuItem item) {
        return new MenuItemResponse(
                item.getId(),
                item.getRestaurant().getId(),
                item.getName(),
                item.getDescription(),
                item.getCategory(),
                item.getPrice(),
                item.isAvailable(),
                item.isVeg(),
                item.getPrepTimeMinutes(),
                item.getCreatedAt(),
                item.getUpdatedAt()
        );
    }
}
