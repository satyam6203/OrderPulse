package com.TomatoLive.User.Dto;

import com.TomatoLive.User.Models.UserAddress;

import java.time.Instant;
import java.util.UUID;

public record UserAddressResponse(
        UUID id,
        UUID userId,
        String label,
        String addressLine1,
        String addressLine2,
        String city,
        String state,
        String postalCode,
        String country,
        Double latitude,
        Double longitude,
        String deliveryInstructions,
        boolean defaultAddress,
        Instant createdAt,
        Instant updatedAt
) {
    public static UserAddressResponse from(UserAddress address) {
        return new UserAddressResponse(
                address.getId(),
                address.getUser().getId(),
                address.getLabel(),
                address.getAddressLine1(),
                address.getAddressLine2(),
                address.getCity(),
                address.getState(),
                address.getPostalCode(),
                address.getCountry(),
                address.getLatitude(),
                address.getLongitude(),
                address.getDeliveryInstructions(),
                address.isDefaultAddress(),
                address.getCreatedAt(),
                address.getUpdatedAt()
        );
    }
}
