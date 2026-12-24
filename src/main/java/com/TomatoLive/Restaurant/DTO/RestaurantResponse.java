package com.TomatoLive.Restaurant.DTO;

import com.TomatoLive.Restaurant.Enums.RestaurantStatus;
import com.TomatoLive.Restaurant.Models.Restaurant;

import java.time.Instant;
import java.util.UUID;

public record RestaurantResponse(
        UUID id,
        UUID ownerId,
        String name,
        String description,
        String cuisineType,
        String phone,
        String addressLine1,
        String addressLine2,
        String city,
        Double latitude,
        Double longitude,
        RestaurantStatus status,
        Integer avgPrepTimeMinutes,
        boolean evalActor,
        Instant createdAt,
        Instant updatedAt
) {
    public static RestaurantResponse from(Restaurant restaurant) {
        return new RestaurantResponse(
                restaurant.getId(),
                restaurant.getOwner().getId(),
                restaurant.getName(),
                restaurant.getDescription(),
                restaurant.getCuisineType(),
                restaurant.getPhone(),
                restaurant.getAddressLine1(),
                restaurant.getAddressLine2(),
                restaurant.getCity(),
                restaurant.getLatitude(),
                restaurant.getLongitude(),
                restaurant.getStatus(),
                restaurant.getAvgPrepTimeMinutes(),
                restaurant.isEvalActor(),
                restaurant.getCreatedAt(),
                restaurant.getUpdatedAt()
        );
    }
}
