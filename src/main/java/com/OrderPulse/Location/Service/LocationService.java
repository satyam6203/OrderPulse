package com.OrderPulse.Location.Service;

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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates rider location writes through LocationStore (Redis GEO when REDIS_URL
 * is configured, otherwise in-memory spatial grid) without writing to Postgres on every ping.
 * Dirty coordinates are flushed periodically using a targeted query that leaves @Version untouched.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class LocationService {

    private final LocationStore locationStore;
    private final RiderRepository riderRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;
    private final TransactionTemplate transactionTemplate;

    private final ConcurrentHashMap<UUID, RiderLocation> pendingFlush = new ConcurrentHashMap<>();
    private final Set<UUID> knownOnlineInDb = ConcurrentHashMap.newKeySet();

    public RiderLocation recordLocation(UUID riderId, double latitude, double longitude) {
        Instant now = Instant.now();
        RiderLocation location = indexLocation(riderId, latitude, longitude, now);
        if (knownOnlineInDb.add(riderId)) {
            // One-time DB bootstrap/online flip inside an explicit tx (leaves @Version untouched)
            transactionTemplate.executeWithoutResult(status -> persistSingleLocation(riderId, location));
        } else {
            pendingFlush.put(riderId, location);
        }
        eventPublisher.publishEvent(new RiderLocationUpdatedEvent(riderId, latitude, longitude, now));
        return location;
    }

    public RiderLocation indexLocation(UUID riderId, double latitude, double longitude, Instant timestamp) {
        return locationStore.put(riderId, latitude, longitude, timestamp);
    }

    public Optional<RiderLocation> getLocation(UUID riderId) {
        Optional<RiderLocation> live = locationStore.get(riderId);
        if (live.isPresent()) {
            return live;
        }
        return riderRepository.findById(riderId)
                .filter(r -> r.getLatitude() != null && r.getLongitude() != null && r.getLastLocationAt() != null)
                .map(r -> new RiderLocation(r.getId(), r.getLatitude(), r.getLongitude(), r.getLastLocationAt()));
    }

    public boolean isOnline(UUID riderId, Instant now) {
        return locationStore.isOnline(riderId, now);
    }

    public List<NearbyRider> findNearestRiders(
            double centerLat,
            double centerLng,
            double radiusKm,
            int limit,
            Set<UUID> excludedRiderIds
    ) {
        Instant cutoff = Instant.now().minusSeconds(appProperties.getLocation().getOfflineAfterSeconds());
        return locationStore.findNearest(centerLat, centerLng, radiusKm, limit, excludedRiderIds, cutoff);
    }

    @Scheduled(fixedDelay = 10000)
    @Transactional
    public int sweepOfflineRiders() {
        flushPendingLocations();

        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(appProperties.getLocation().getOfflineAfterSeconds());

        int evicted = locationStore.evictStale(cutoff);
        if (evicted > 0) {
            knownOnlineInDb.removeIf(id -> !locationStore.isOnline(id, now));
        }
        int dbMarked = riderRepository.markStaleRidersOffline(cutoff, now);
        if (evicted > 0 || dbMarked > 0) {
            log.debug("Offline sweep evicted {} riders from store and marked {} offline in DB", evicted, dbMarked);
        }
        return Math.max(evicted, dbMarked);
    }

    @Transactional
    public int flushPendingLocations() {
        if (pendingFlush.isEmpty()) {
            return 0;
        }
        int flushed = 0;
        for (UUID riderId : List.copyOf(pendingFlush.keySet())) {
            RiderLocation loc = pendingFlush.remove(riderId);
            if (loc == null) {
                continue;
            }
            persistSingleLocation(riderId, loc);
            flushed++;
        }
        return flushed;
    }

    private void persistSingleLocation(UUID riderId, RiderLocation loc) {
        int updated = riderRepository.updateLocationWithoutVersion(
                riderId, loc.latitude(), loc.longitude(), loc.updatedAt(), RiderStatus.ONLINE
        );
        if (updated == 0) {
            riderRepository.save(Rider.builder()
                    .id(riderId)
                    .capacity(2)
                    .activeOrderCount(0)
                    .status(RiderStatus.ONLINE)
                    .latitude(loc.latitude())
                    .longitude(loc.longitude())
                    .lastLocationAt(loc.updatedAt())
                    .build());
        }
    }

    public void removeFromIndex(UUID riderId) {
        pendingFlush.remove(riderId);
        knownOnlineInDb.remove(riderId);
        locationStore.remove(riderId);
    }

    public int getActiveIndexedCount() {
        return locationStore.activeCount();
    }
}
