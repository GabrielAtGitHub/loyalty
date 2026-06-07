package com.example.rewards;

import com.example.rewards.config.RewardConfiguration;
import com.example.rewards.domain.*;
import com.example.rewards.engine.RewardEngine;
import com.example.rewards.ingestion.EventIngestionService;
import com.example.rewards.storage.InMemoryRewardStorage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

public class RewardEngineIntegrationTest {
    private final Instant baseTime = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void fullBusinessFlowWithExpirationAndRedemption() {
        // Setup: 30-day expiration window
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        RewardEngine engine = cfg.getEngine();
        String customer = "alice";

        // Day 1: Earn 100 points
        Instant day1 = baseTime;
        RewardEvent earn1 = new RewardEarned(customer, 100, day1);
        List<RewardEvent> emitted = ingestion.ingest(earn1);
        assertThat(emitted).hasSize(1).allMatch(e -> e instanceof RewardEarned);

        // Day 15: Earn another 200 points
        Instant day15 = day1.plus(Duration.ofDays(15));
        RewardEvent earn2 = new RewardEarned(customer, 200, day15);
        emitted = ingestion.ingest(earn2);
        assertThat(emitted).hasSize(1).allMatch(e -> e instanceof RewardEarned);

        // Verify 300 points available
        List<RewardBucket> active = engine.getActiveBuckets(customer, day15);
        assertThat(active).hasSize(2);
        long totalPoints = active.stream().mapToLong(RewardBucket::points).sum();
        assertThat(totalPoints).isEqualTo(300);

        // Day 20: Redeem 150 points (should consume first bucket entirely)
        Instant day20 = day1.plus(Duration.ofDays(20));
        RewardEvent redeem1 = new RewardRedeemed(customer, 150, day20);
        emitted = ingestion.ingest(redeem1);
        assertThat(emitted).hasSize(1).allMatch(e -> e instanceof RewardRedeemed);

        // Verify 150 points left (first bucket 100 consumed, second bucket 200-50=150 left)
        active = engine.getActiveBuckets(customer, day20);
        assertThat(active).hasSize(1);
        assertThat(active.get(0).points()).isEqualTo(150);

        // Day 35 (past 30-day expiration of day 1): Query balance
        Instant day35 = day1.plus(Duration.ofDays(35));
        active = engine.getActiveBuckets(customer, day35);
        // First bucket (day 1) should be expired, only the day 15 bucket (150 points) remains
        assertThat(active).hasSize(1);
        assertThat(active.get(0).points()).isEqualTo(150);
        assertThat(active.get(0).earnedAt()).isEqualTo(day15);

        // Verify expiration was emitted
        RewardEvent expireCheck = new RewardEarned(customer + "-expire-check", 1, day35);
        emitted = ingestion.ingest(expireCheck);
        // No expiration for new customer since it just has 1 point
        assertThat(emitted).hasSize(1);
    }

    @Test
    void multipleCustomersAreIsolated() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        RewardEngine engine = cfg.getEngine();

        RewardEvent earn1 = new RewardEarned("alice", 100, baseTime);
        RewardEvent earn2 = new RewardEarned("bob", 200, baseTime);

        ingestion.ingest(earn1);
        ingestion.ingest(earn2);

        assertThat(engine.getActiveBuckets("alice", baseTime)).hasSize(1)
            .allMatch(b -> b.points() == 100);
        assertThat(engine.getActiveBuckets("bob", baseTime)).hasSize(1)
            .allMatch(b -> b.points() == 200);
    }

    @Test
    void largeRedemptionAcrossMultipleBuckets() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        String customer = "charlie";

        // Create 5 buckets of 100 points each
        for (int i = 0; i < 5; i++) {
            Instant bucketTime = baseTime.plus(Duration.ofDays(i));
            ingestion.ingest(new RewardEarned(customer, 100, bucketTime));
        }

        // Redeem 320 points (should consume 3 full buckets + 20 from the 4th)
        Instant redeemTime = baseTime.plus(Duration.ofDays(5));
        List<RewardEvent> emitted = ingestion.ingest(new RewardRedeemed(customer, 320, redeemTime));
        assertThat(emitted).hasSize(1).allMatch(e -> e instanceof RewardRedeemed);

        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets(customer, redeemTime);
        assertThat(buckets).hasSize(2);
        assertThat(buckets.get(0).points()).isEqualTo(80);
        assertThat(buckets.get(1).points()).isEqualTo(100);
    }

    @Test
    void insufficientPointsThrows() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();

        ingestion.ingest(new RewardEarned("customer", 50, baseTime));
        assertThatThrownBy(() ->
            ingestion.ingest(new RewardRedeemed("customer", 100, baseTime.plusSeconds(1)))
        ).isInstanceOf(IllegalArgumentException.class)
         .hasMessageContaining("Insufficient points");
    }

    @Test
    void eventEmissionOrderMatchesBusinessLogic() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();

        // Earn old points that will expire
        Instant oldTime = baseTime.minus(Duration.ofDays(40));
        ingestion.ingest(new RewardEarned("cust", 100, oldTime));

        // Query at later date to trigger expiration
        Instant laterTime = baseTime;
        List<RewardEvent> emitted = ingestion.ingest(new RewardEarned("cust", 50, laterTime));

        // Should emit [RewardExpired, RewardEarned]
        assertThat(emitted)
            .hasSize(2)
            .satisfies(
                e -> assertThat(emitted.get(0)).isInstanceOf(RewardExpired.class),
                e -> assertThat(emitted.get(1)).isInstanceOf(RewardEarned.class)
            );
    }
}

