package com.example.rewards;

import com.example.rewards.domain.RewardBucket;
import com.example.rewards.domain.RewardExpired;
import com.example.rewards.expiration.EventDrivenExpirationService;
import com.example.rewards.storage.InMemoryRewardStorage;
import com.example.rewards.storage.RewardStorage;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

public class EventExpirationPropertyTest {

    @Property
    void expiredBucketsAreAlwaysRemoved(@ForAll @IntRange(min = 1, max = 1000) int points,
                                        @ForAll @IntRange(min = 40, max = 200) int daysOld) {
        RewardStorage storage = new InMemoryRewardStorage();
        EventDrivenExpirationService expiration = new EventDrivenExpirationService(
            storage,
            Duration.ofDays(30)
        );

        Instant now = Instant.parse("2026-06-08T00:00:00Z");
        Instant earnedAt = now.minus(Duration.ofDays((long) daysOld));

        storage.putBucket("cust", new RewardBucket(points, earnedAt));
        assertThat(storage.loadBuckets("cust")).hasSize(1);

        List<RewardExpired> expired =expiration.expireForCustomer("cust", now);

        assertThat(storage.loadBuckets("cust")).isEmpty();
        assertThat(expired).hasSize(1);
        assertThat(expired.get(0).points()).isEqualTo(points);
    }

    @Property
    void bucketsWithinWindowAreNeverExpired(@ForAll @IntRange(min = 1, max = 1000) int points,
                                            @ForAll @IntRange(min = 1, max = 28) int daysOld) {
        RewardStorage storage = new InMemoryRewardStorage();
        EventDrivenExpirationService expiration = new EventDrivenExpirationService(
            storage,
            Duration.ofDays(30)
        );

        Instant now = Instant.parse("2026-06-08T00:00:00Z");
        Instant earnedAt = now.minus(Duration.ofDays((long) daysOld));

        storage.putBucket("cust", new RewardBucket(points, earnedAt));
        List<RewardExpired> expired = expiration.expireForCustomer("cust", now);

        assertThat(storage.loadBuckets("cust")).hasSize(1);
        assertThat(expired).isEmpty();
    }

    @Property
    void expirationRespectsBoundary(@ForAll @IntRange(min = 1, max = 10000) long points) {
        RewardStorage storage = new InMemoryRewardStorage();
        Duration window = Duration.ofDays(30);
        EventDrivenExpirationService expiration = new EventDrivenExpirationService(storage, window);

        Instant now = Instant.parse("2026-06-08T00:00:00Z");
        Instant atBoundary = now.minus(window);

        storage.putBucket("cust", new RewardBucket(points, atBoundary));
        List<RewardExpired> expired = expiration.expireForCustomer("cust", now);

        assertThat(storage.loadBuckets("cust")).hasSize(1);
        assertThat(expired).isEmpty();
    }

    @Property
    void multipleExpiredBucketsAllRemoved(@ForAll @IntRange(min = 1, max = 5) int bucketCount) {
        RewardStorage storage = new InMemoryRewardStorage();
        EventDrivenExpirationService expiration = new EventDrivenExpirationService(
            storage,
            Duration.ofDays(30)
        );

        Instant now = Instant.parse("2026-06-08T00:00:00Z");
        long totalPoints = 0;

        for (int i = 0; i < bucketCount; i++) {
            long points = 100 + i;
            Instant earnedAt = now.minus(Duration.ofDays(40 + i));
            storage.putBucket("cust", new RewardBucket(points, earnedAt));
            totalPoints += points;
        }

        assertThat(storage.loadBuckets("cust")).hasSize(bucketCount);
        List<RewardExpired> expired = expiration.expireForCustomer("cust", now);

        assertThat(storage.loadBuckets("cust")).isEmpty();
        assertThat(expired).hasSize(bucketCount);
        long emittedPoints = expired.stream().mapToLong(RewardExpired::points).sum();
        assertThat(emittedPoints).isEqualTo(totalPoints);
    }
}

