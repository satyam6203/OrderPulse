package com.OrderPulse.Location.Models;

import java.util.UUID;

public record NearbyRider(
        UUID riderId,
        double latitude,
        double longitude,
        double distanceKm
) {
}
