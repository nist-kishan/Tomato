package com.tomato.location;

import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Redis GEO store for rider pings and online tracking.
 * Uses:
 * - riders:geo  (GEO set: longitude, latitude, member = riderId)
 * - riders:seen (ZSET: score = epoch seconds, member = riderId)
 */
@Repository
public class RedisRiderLocationStore implements LocationWriter, LocationReader, OfflineRiderCleaner {

    public static final String GEO_KEY = "riders:geo";
    public static final String SEEN_KEY = "riders:seen";

    private final StringRedisTemplate redis;

    public RedisRiderLocationStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void recordPing(UUID riderId, double lat, double lng, Instant seenAt) {
        String member = riderId.toString();
        redis.opsForGeo().add(GEO_KEY, new Point(lng, lat), member);
        redis.opsForZSet().add(SEEN_KEY, member, seenAt.getEpochSecond());
    }

    @Override
    public List<UUID> findNearestOnlineRiders(double lat, double lng, double radiusKm, Instant minSeenAt) {
        Circle circle = new Circle(new Point(lng, lat), new Distance(radiusKm, Metrics.KILOMETERS));
        RedisGeoCommands.GeoRadiusCommandArgs args = RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
                .sortAscending();
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = redis.opsForGeo().radius(GEO_KEY, circle, args);
        if (results == null) {
            return List.of();
        }

        double minScore = minSeenAt.getEpochSecond();
        List<String> members = new ArrayList<>();
        for (var result : results) {
            members.add(result.getContent().getName());
        }
        if (members.isEmpty()) {
            return List.of();
        }

        // Batched ZMSCORE (single Redis round-trip instead of N+1 score calls)
        List<Double> scores = redis.opsForZSet().score(SEEN_KEY, members.toArray(new Object[0]));
        List<UUID> online = new ArrayList<>();
        for (int i = 0; i < members.size(); i++) {
            Double score = (scores != null && i < scores.size()) ? scores.get(i) : null;
            if (score != null && score >= minScore) {
                try {
                    online.add(UUID.fromString(members.get(i)));
                } catch (IllegalArgumentException ignored) {
                    // Ignore malformed keys in Redis
                }
            }
        }
        return online;
    }

    @Override
    public Optional<RiderLocation> getRiderLocation(UUID riderId) {
        List<Point> points = redis.opsForGeo().position(GEO_KEY, riderId.toString());
        if (points == null || points.isEmpty() || points.getFirst() == null) {
            return Optional.empty();
        }
        Point p = points.getFirst();
        return Optional.of(new RiderLocation(riderId, p.getY(), p.getX()));
    }

    @Override
    public long evictStaleRiders(Instant cutoff) {
        Set<String> stale = redis.opsForZSet().rangeByScore(SEEN_KEY, Double.NEGATIVE_INFINITY, cutoff.getEpochSecond());
        if (stale == null || stale.isEmpty()) {
            return 0;
        }
        String[] geoMembers = stale.toArray(new String[0]);
        Object[] zsetMembers = stale.toArray(new Object[0]);
        redis.opsForGeo().remove(GEO_KEY, geoMembers);
        Long removed = redis.opsForZSet().remove(SEEN_KEY, zsetMembers);
        return removed == null ? 0 : removed;
    }
}
