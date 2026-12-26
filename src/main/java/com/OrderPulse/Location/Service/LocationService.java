package com.OrderPulse.Location.Service;

import com.OrderPulse.Common.GeoUtils;
import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Location.Events.RiderLocationUpdatedEvent;
import com.OrderPulse.Location.Models.NearbyRider;
import com.OrderPulse.Location.Models.RiderLocation;
import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Models.Rider;
import com.OrderPulse.Rider.Repository.RiderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
 * In-memory spatial-grid geo index for high-frequency rider pings (O(1) writes,
 * fast nearby radius scans) paired with DB persistence for rider status recovery.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class LocationService {

    private static final double CELL_SIZE_DEGREES = 0.01; // ~1.1 km at equator
    private static final double KM_PER_DEGREE_LAT = 111.32;

    private final RiderRepository riderRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    private final ConcurrentHashMap<UUID, RiderLocation> liveLocations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> riderCells = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Set<UUID>> grid = new ConcurrentHashMap<>();

    @Transactional
    public RiderLocation recordLocation(UUID riderId, double latitude, double longitude) {
        Instant now = Instant.now();
        RiderLocation location = indexLocation(riderId, latitude, longitude, now);

        Rider rider = riderRepository.findById(riderId).orElseGet(() -> Rider.builder()
                .id(riderId)
                .capacity(2)
                .activeOrderCount(0)
                .status(RiderStatus.ONLINE)
                .build());
        rider.setLatitude(latitude);
        rider.setLongitude(longitude);
        rider.setLastLocationAt(now);
        rider.setStatus(RiderStatus.ONLINE);
        riderRepository.save(rider);

        eventPublisher.publishEvent(new RiderLocationUpdatedEvent(riderId, latitude, longitude, now));
        return location;
    }

    public RiderLocation indexLocation(UUID riderId, double latitude, double longitude, Instant timestamp) {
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

    public Optional<RiderLocation> getLocation(UUID riderId) {
        RiderLocation loc = liveLocations.get(riderId);
        if (loc == null) {
            return riderRepository.findById(riderId)
                    .filter(r -> r.getLatitude() != null && r.getLongitude() != null && r.getLastLocationAt() != null)
                    .map(r -> new RiderLocation(r.getId(), r.getLatitude(), r.getLongitude(), r.getLastLocationAt()));
        }
        return Optional.of(loc);
    }

    public boolean isOnline(UUID riderId, Instant now) {
        RiderLocation loc = liveLocations.get(riderId);
        return loc != null && !loc.updatedAt().isBefore(
                now.minusSeconds(appProperties.getLocation().getOfflineAfterSeconds())
        );
    }

    public List<NearbyRider> findNearestRiders(
            double centerLat,
            double centerLng,
            double radiusKm,
            int limit,
            Set<UUID> excludedRiderIds
    ) {
        Instant cutoff = Instant.now().minusSeconds(appProperties.getLocation().getOfflineAfterSeconds());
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
                for (int lg = minLngBucket; lg <= maxLngBucket; lg++) {
                    Set<UUID> bucket = grid.get(packKey(lb, lg));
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

    @Scheduled(fixedDelay = 10000)
    @Transactional
    public int sweepOfflineRiders() {
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(appProperties.getLocation().getOfflineAfterSeconds());

        int evicted = 0;
        for (RiderLocation loc : liveLocations.values()) {
            if (loc.updatedAt().isBefore(cutoff)) {
                if (liveLocations.remove(loc.riderId(), loc)) {
                    Long cell = riderCells.remove(loc.riderId());
                    if (cell != null) {
                        Set<UUID> bucket = grid.get(cell);
                        if (bucket != null) {
                            bucket.remove(loc.riderId());
                        }
                    }
                    evicted++;
                }
            }
        }

        int dbMarked = riderRepository.markStaleRidersOffline(cutoff, now);
        if (evicted > 0 || dbMarked > 0) {
            log.debug("Offline sweep evicted {} riders from index and marked {} offline in DB", evicted, dbMarked);
        }
        return Math.max(evicted, dbMarked);
    }

    public void removeFromIndex(UUID riderId) {
        liveLocations.remove(riderId);
        Long cell = riderCells.remove(riderId);
        if (cell != null) {
            Set<UUID> bucket = grid.get(cell);
            if (bucket != null) {
                bucket.remove(riderId);
            }
        }
    }

    public int getActiveIndexedCount() {
        return liveLocations.size();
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
