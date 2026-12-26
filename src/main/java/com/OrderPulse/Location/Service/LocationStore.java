package com.OrderPulse.Location.Service;

import com.OrderPulse.Location.Models.NearbyRider;
import com.OrderPulse.Location.Models.RiderLocation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface LocationStore {

    RiderLocation put(UUID riderId, double latitude, double longitude, Instant timestamp);

    Optional<RiderLocation> get(UUID riderId);

    boolean isOnline(UUID riderId, Instant now);

    List<NearbyRider> findNearest(
            double centerLat,
            double centerLng,
            double radiusKm,
            int limit,
            Set<UUID> excludedRiderIds,
            Instant cutoff
    );

    int evictStale(Instant cutoff);

    void remove(UUID riderId);

    int activeCount();
}
