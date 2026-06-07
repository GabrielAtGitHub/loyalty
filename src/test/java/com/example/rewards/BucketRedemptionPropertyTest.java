package com.example.rewards;

import com.example.rewards.domain.RewardBucket;
import com.example.rewards.domain.RewardRedeemed;
import com.example.rewards.engine.RewardEngine;
import com.example.rewards.expiration.EventDrivenExpirationService;
import com.example.rewards.storage.InMemoryRewardStorage;
import com.example.rewards.storage.RewardStorage;
import net.jqwik.api.*;

import net.jqwik.api.constraints.IntRange;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

public class BucketRedemptionPropertyTest {
    private static final Instant BASE = Instant.parse("2026-06-08T00:00:00Z");

    @Property
    void redemptionConsumesFifo(@ForAll @IntRange(min = 1, max = 10) int numBuckets,
                                @ForAll @IntRange(min = 1, max = 50) int pointsPerBucket,
                                @ForAll @IntRange(min = 1, max = 400) int redeemAmount) {
        Assume.that(redeemAmount <= numBuckets * pointsPerBucket);

        RewardStorage storage = new InMemoryRewardStorage();
        RewardEngine engine = new RewardEngine(
            storage,
            new EventDrivenExpirationService(storage, Duration.ofDays(30))
        );

        // Create buckets in time order
        for (int i = 0; i < numBuckets; i++) {
            Instant earnedAt = BASE.plus(Duration.ofSeconds(i));
            storage.putBucket("cust", new RewardBucket(pointsPerBucket, earnedAt));
        }

        // Redeem
        engine.redeem(new RewardRedeemed("cust", redeemAmount, BASE.plus(Duration.ofSeconds(numBuckets))));

        // Invariant: oldest buckets should be consumed first (FIFO)
        List<RewardBucket> remaining = storage.loadBuckets("cust");
        long totalRemaining = remaining.stream().mapToLong(RewardBucket::points).sum();
        assertThat(totalRemaining).isEqualTo((long) numBuckets * pointsPerBucket - redeemAmount);

        // Invariant: if fully consumed buckets exist, the first one should be partial or next full
        int fullyConsumedBuckets = redeemAmount / pointsPerBucket;
        int remainder = redeemAmount % pointsPerBucket;

        if (remainder == 0) {
            // Exactly consumed N full buckets
            assertThat(remaining).hasSize(numBuckets - fullyConsumedBuckets);
            if (!remaining.isEmpty()) {
                assertThat(remaining.get(0).points()).isEqualTo(pointsPerBucket);
            }
        } else {
            // Partial consumption of N+1 th bucket
            int expectedRemainingBuckets = numBuckets - fullyConsumedBuckets;
            assertThat(remaining).hasSize(expectedRemainingBuckets);
            if (expectedRemainingBuckets > 0) {
                assertThat(remaining.get(0).points()).isEqualTo(pointsPerBucket - remainder);
            }
        }
    }

    @Property
    void exactRedemptionConsumesAllBuckets(@ForAll @IntRange(min = 1, max = 5) int numBuckets,
                                           @ForAll @IntRange(min = 10, max = 100) int pointsPerBucket) {
        RewardStorage storage = new InMemoryRewardStorage();
        RewardEngine engine = new RewardEngine(
            storage,
            new EventDrivenExpirationService(storage, Duration.ofDays(30))
        );

        long totalPoints = (long) numBuckets * pointsPerBucket;

        // Create buckets
        for (int i = 0; i < numBuckets; i++) {
            Instant earnedAt = BASE.plus(Duration.ofSeconds(i));
            storage.putBucket("cust", new RewardBucket(pointsPerBucket, earnedAt));
        }

        // Redeem exactly all points
        engine.redeem(new RewardRedeemed("cust", totalPoints, BASE.plus(Duration.ofSeconds(numBuckets))));

        // Invariant: no buckets remain
        assertThat(storage.loadBuckets("cust")).isEmpty();
    }

    @Property
    void redemptionOrderPreservesBucketOrder(@ForAll @IntRange(min = 1, max = 5) int numBuckets) {
        RewardStorage storage = new InMemoryRewardStorage();
        RewardEngine engine = new RewardEngine(
            storage,
            new EventDrivenExpirationService(storage, Duration.ofDays(30))
        );

        // Create buckets with varying points
        long[] pointsArray = new long[numBuckets];
        for (int i = 0; i < numBuckets; i++) {
            pointsArray[i] = 100 + i * 10;
            Instant earnedAt = BASE.plus(Duration.ofSeconds(i));
            storage.putBucket("cust", new RewardBucket(pointsArray[i], earnedAt));
        }

        // Redeem a portion (only if at least 2 buckets, else redeem from first)
        long redeemAmount = pointsArray[0] + (numBuckets > 1 ? pointsArray[1] / 2 : 0);
        if (redeemAmount > 0) {
            engine.redeem(new RewardRedeemed("cust", redeemAmount, BASE.plus(Duration.ofSeconds(numBuckets))));
        }

        // Invariant: remaining buckets should be in the same earnedAt order (FIFO)
        List<RewardBucket> remaining = storage.loadBuckets("cust");
        if (remaining.size() > 1) {
            for (int i = 0; i < remaining.size() - 1; i++) {
                assertThat(remaining.get(i).earnedAt()).isBefore(remaining.get(i + 1).earnedAt());
            }
        }
    }

    @Property
    void insufficientPointsNeverConsumesPartially(@ForAll @IntRange(min = 1, max = 5) int numBuckets,
                                                   @ForAll @IntRange(min = 1, max = 100) int pointsPerBucket) {
        RewardStorage storage = new InMemoryRewardStorage();
        RewardEngine engine = new RewardEngine(
            storage,
            new EventDrivenExpirationService(storage, Duration.ofDays(30))
        );

        long totalPoints = (long) numBuckets * pointsPerBucket;

        // Create buckets
        for (int i = 0; i < numBuckets; i++) {
            Instant earnedAt = BASE.plus(Duration.ofSeconds(i));
            storage.putBucket("cust", new RewardBucket(pointsPerBucket, earnedAt));
        }

        // Try to redeem more than available
        long tooMuch = totalPoints + 1;
        List<RewardBucket> beforeAttempt = storage.loadBuckets("cust");

        assertThatThrownBy(() ->
            engine.redeem(new RewardRedeemed("cust", tooMuch, BASE.plus(Duration.ofSeconds(numBuckets))))
        ).isInstanceOf(IllegalArgumentException.class);

        // Invariant: storage state should be unchanged after failed redemption
        List<RewardBucket> afterAttempt = storage.loadBuckets("cust");
        assertThat(afterAttempt).hasSize(beforeAttempt.size());
        for (int i = 0; i < beforeAttempt.size(); i++) {
            assertThat(afterAttempt.get(i).points()).isEqualTo(beforeAttempt.get(i).points());
        }
    }
}

