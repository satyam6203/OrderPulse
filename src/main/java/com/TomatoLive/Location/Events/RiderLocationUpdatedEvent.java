package com.TomatoLive.Location.Events;

import java.time.Instant;
import java.util.UUID;

public record RiderLocationUpdatedEvent(
        UUID riderId,
        double latitude,
        double longitude,
        Instant updatedAt
) {
}
