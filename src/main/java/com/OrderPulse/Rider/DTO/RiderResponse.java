package com.OrderPulse.Rider.DTO;

import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Models.Rider;

import java.time.Instant;
import java.util.UUID;

public record RiderResponse(
        UUID id,
        Integer capacity,
        Integer activeOrderCount,
        RiderStatus status,
        Double latitude,
        Double longitude,
        Instant lastLocationAt,
        String vehicleType,
        boolean evalActor
) {
    public static RiderResponse from(Rider rider) {
        return new RiderResponse(
                rider.getId(),
                rider.getCapacity(),
                rider.getActiveOrderCount(),
                rider.getStatus(),
                rider.getLatitude(),
                rider.getLongitude(),
                rider.getLastLocationAt(),
                rider.getVehicleType(),
                rider.isEvalActor()
        );
    }
}
