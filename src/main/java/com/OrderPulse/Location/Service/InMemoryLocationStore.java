package com.OrderPulse.Location.Service;

import com.OrderPulse.Common.GeoUtils;
import com.OrderPulse.Location.Models.NearbyRider;
import com.OrderPulse.Location.Models.RiderLocation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory spatial-grid geo index (~1.1 km cells) for O(1) concurrent rider writes.
 */
public class InMemoryLocationStore implements LocationStore {

    private static final double CELL_SIZE_DEGREES = 0.01;
    private static final double KM_PER_DEGREE_LAT = 111.32;

    private final long offlineAfterSeconds;
    private final ConcurrentHashMap<UUID, RiderLocation> liveLocations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> riderCells = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Set<UUID>> grid = new ConcurrentHashMap<>();

    public InMemoryLocationStore(long offlineAfterSeconds) {
        this.offlineAfterSeconds = offlineAfterSeconds;
    }

    @Override
    public RiderLocation put(UUID riderId, double latitude, double longitude, Instant timestamp) {
        RiderLocation location = new RiderLocation(riderId, latitude, longitude, timestamp);
        long newCell = cellKey(latitude, longitude);

        liveLocations.put(riderId, location);
        Long previousCell = riderCells.put(riderId, newCell);
        if (previousCell != null && previousCell != newCell) {
            Set<UUID> oldBucket = grid.get(previousCell);
            if (oldBucket != null) {
                oldBucket.remove(riderId);
            }
        }
        grid.computeIfAbsent(newCell, k -> ConcurrentHashMap.newKeySet()).add(riderId);
        return location;
    }

    @Override
    public Optional<RiderLocation> get(UUID riderId) {
        return Optional.ofNullable(liveLocations.get(riderId));
    }

    @Override
    public boolean isOnline(UUID riderId, Instant now) {
        RiderLocation loc = liveLocations.get(riderId);
        return loc != null && !loc.updatedAt().isBefore(now.minusSeconds(offlineAfterSeconds));
    }

    @Override
    public List<NearbyRider> findNearest(
            double centerLat,
            double centerLng,
            double radiusKm,
            int limit,
            Set<UUID> excludedRiderIds,
            Instant cutoff
    ) {
        double latDelta = radiusKm / KM_PER_DEGREE_LAT;
        double cosLat = Math.max(0.01, Math.cos(Math.toRadians(centerLat)));
        double lngDelta = radiusKm / (KM_PER_DEGREE_LAT * cosLat);

        int minLatBucket = toBucket(centerLat - latDelta);
        int maxLatBucket = toBucket(centerLat + latDelta);
        int minLngBucket = toBucket(centerLng - lngDelta);
        int maxLngBucket = toBucket(centerLng + lngDelta);

        Set<UUID> candidates = new HashSet<>();
        long bucketSpan = (long) (maxLatBucket - minLatBucket + 1) * (maxLngBucket - minLngBucket + 1);
        if (bucketSpan <= 2500) {
            for (int lb = minLatBucket; lb <= maxLatBucket; lb++) {
                for (int gb = minLngBucket; gb <= maxLngBucket; gb++) {
                    Set<UUID> bucket = grid.get(packKey(lb, gb));
                    if (bucket != null) {
                        candidates.addAll(bucket);
                    }
                }
            }
        } else {
            candidates.addAll(liveLocations.keySet());
        }

        List<NearbyRider> results = new ArrayList<>();
        for (UUID riderId : candidates) {
            if (excludedRiderIds != null && excludedRiderIds.contains(riderId)) {
                continue;
            }
            RiderLocation loc = liveLocations.get(riderId);
            if (loc == null || loc.updatedAt().isBefore(cutoff)) {
                continue;
            }
            double dist = GeoUtils.haversineKm(centerLat, centerLng, loc.latitude(), loc.longitude());
            if (dist <= radiusKm) {
                results.add(new NearbyRider(riderId, loc.latitude(), loc.longitude(), dist));
            }
        }

        results.sort(Comparator.comparingDouble(NearbyRider::distanceKm));
        return results.size() > limit ? results.subList(0, limit) : results;
    }

    @Override
    public int evictStale(Instant cutoff) {
        int evicted = 0;
        for (RiderLocation loc : liveLocations.values()) {
            if (loc.updatedAt().isBefore(cutoff) && liveLocations.remove(loc.riderId(), loc)) {
                removeCell(loc.riderId());
                evicted++;
            }
        }
        return evicted;
    }

    @Override
    public void remove(UUID riderId) {
        liveLocations.remove(riderId);
        removeCell(riderId);
    }

    @Override
    public int activeCount() {
        return liveLocations.size();
    }

    private void removeCell(UUID riderId) {
        Long cell = riderCells.remove(riderId);
        if (cell != null) {
            Set<UUID> bucket = grid.get(cell);
            if (bucket != null) {
                bucket.remove(riderId);
            }
        }
    }

    private long cellKey(double lat, double lng) {
        return packKey(toBucket(lat), toBucket(lng));
    }

    private int toBucket(double degrees) {
        return (int) Math.floor(degrees / CELL_SIZE_DEGREES);
    }

    private long packKey(int latBucket, int lngBucket) {
        return (((long) latBucket) << 32) | (lngBucket & 0xffffffffL);
    }
}
