package com.OrderPulse.Location.Service;

import com.OrderPulse.Location.Models.NearbyRider;
import com.OrderPulse.Location.Models.RiderLocation;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Redis GEO location store with a 60s (configurable) TTL last-seen key per rider.
 */
public class RedisGeoLocationStore implements LocationStore {

    private static final String GEO_KEY = "orderpulse:riders:geo";
    private static final String SEEN_KEY_PREFIX = "orderpulse:riders:seen:";

    private final StringRedisTemplate redisTemplate;
    private final long offlineAfterSeconds;

    public RedisGeoLocationStore(StringRedisTemplate redisTemplate, long offlineAfterSeconds) {
        this.redisTemplate = redisTemplate;
        this.offlineAfterSeconds = offlineAfterSeconds;
    }

    @Override
    public RiderLocation put(UUID riderId, double latitude, double longitude, Instant timestamp) {
        String member = riderId.toString();
        redisTemplate.opsForGeo().add(GEO_KEY, new Point(longitude, latitude), member);
        redisTemplate.opsForValue().set(
                SEEN_KEY_PREFIX + member,
                Long.toString(timestamp.toEpochMilli()),
                Duration.ofSeconds(offlineAfterSeconds)
        );
        return new RiderLocation(riderId, latitude, longitude, timestamp);
    }

    @Override
    public Optional<RiderLocation> get(UUID riderId) {
        String member = riderId.toString();
        String seen = redisTemplate.opsForValue().get(SEEN_KEY_PREFIX + member);
        if (seen == null) {
            return Optional.empty();
        }
        List<Point> points = redisTemplate.opsForGeo().position(GEO_KEY, member);
        if (points == null || points.isEmpty() || points.getFirst() == null) {
            return Optional.empty();
        }
        Point pt = points.getFirst();
        return Optional.of(new RiderLocation(
                riderId,
                pt.getY(),
                pt.getX(),
                Instant.ofEpochMilli(Long.parseLong(seen))
        ));
    }

    @Override
    public boolean isOnline(UUID riderId, Instant now) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(SEEN_KEY_PREFIX + riderId));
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
        Circle circle = new Circle(new Point(centerLng, centerLat), new Distance(radiusKm, Metrics.KILOMETERS));
        RedisGeoCommands.GeoRadiusCommandArgs args = RedisGeoCommands.GeoRadiusCommandArgs
                .newGeoRadiusArgs()
                .includeDistance()
                .includeCoordinates()
                .sortAscending();
        GeoResults<RedisGeoCommands.GeoLocation<String>> raw = redisTemplate.opsForGeo().radius(GEO_KEY, circle, args);
        if (raw == null) {
            return List.of();
        }

        List<NearbyRider> results = new ArrayList<>();
        for (GeoResult<RedisGeoCommands.GeoLocation<String>> entry : raw) {
            String member = entry.getContent().getName();
            UUID riderId;
            try {
                riderId = UUID.fromString(member);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (excludedRiderIds != null && excludedRiderIds.contains(riderId)) {
                continue;
            }
            String seen = redisTemplate.opsForValue().get(SEEN_KEY_PREFIX + member);
            if (seen == null) {
                redisTemplate.opsForZSet().remove(GEO_KEY, member);
                continue;
            }
            Instant updatedAt = Instant.ofEpochMilli(Long.parseLong(seen));
            if (updatedAt.isBefore(cutoff)) {
                continue;
            }
            Point pt = entry.getContent().getPoint();
            double distKm = entry.getDistance() != null ? entry.getDistance().getValue() : 0.0;
            results.add(new NearbyRider(riderId, pt.getY(), pt.getX(), distKm));
        }

        results.sort(Comparator.comparingDouble(NearbyRider::distanceKm));
        return results.size() > limit ? results.subList(0, limit) : results;
    }

    @Override
    public int evictStale(Instant cutoff) {
        Set<String> members = redisTemplate.opsForZSet().range(GEO_KEY, 0, -1);
        if (members == null || members.isEmpty()) {
            return 0;
        }
        int evicted = 0;
        for (String member : members) {
            if (!Boolean.TRUE.equals(redisTemplate.hasKey(SEEN_KEY_PREFIX + member))) {
                redisTemplate.opsForZSet().remove(GEO_KEY, member);
                evicted++;
            }
        }
        return evicted;
    }

    @Override
    public void remove(UUID riderId) {
        String member = riderId.toString();
        redisTemplate.opsForZSet().remove(GEO_KEY, member);
        redisTemplate.delete(SEEN_KEY_PREFIX + member);
    }

    @Override
    public int activeCount() {
        Set<String> members = redisTemplate.opsForZSet().range(GEO_KEY, 0, -1);
        if (members == null || members.isEmpty()) {
            return 0;
        }
        int online = 0;
        for (String member : members) {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(SEEN_KEY_PREFIX + member))) {
                online++;
            }
        }
        return online;
    }
}
