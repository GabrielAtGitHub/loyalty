package com.example.rewards;

import com.example.rewards.config.RewardConfiguration;
import com.example.rewards.domain.RewardBucket;
import com.example.rewards.domain.RewardEarned;
import com.example.rewards.domain.RewardRedeemed;
import com.example.rewards.ingestion.EventIngestionService;
import com.example.rewards.storage.InMemoryRewardStorage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

public class EdgeCaseTest {
    private final Instant baseTime = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void zeroPointsEarn() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        InMemoryRewardStorage storage = (InMemoryRewardStorage) cfg.getStorage();

        // Store zero points bucket
        storage.putBucket("cust", new RewardBucket(0, baseTime));

        // Buckets should still be stored (empty buckets are allowed in storage)
        assertThat(storage.loadBuckets("cust")).hasSize(1);
    }

    @Test
    void singlePointRedemption() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();

        ingestion.ingest(new RewardEarned("cust", 100, baseTime));
        ingestion.ingest(new RewardRedeemed("cust", 1, baseTime.plusSeconds(1)));

        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("cust", baseTime.plusSeconds(1));
        assertThat(buckets).hasSize(1);
        assertThat(buckets.get(0).points()).isEqualTo(99);
    }

    @Test
    void redeemExactlyOnePoint() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();

        ingestion.ingest(new RewardEarned("cust", 1, baseTime));
        ingestion.ingest(new RewardRedeemed("cust", 1, baseTime.plusSeconds(1)));

        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("cust", baseTime.plusSeconds(1));
        assertThat(buckets).isEmpty();
    }

    @Test
    void nonExistentCustomerHasNoBuckets() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("nonexistent", baseTime);
        assertThat(buckets).isEmpty();
    }

    @Test
    void redeemFromNonExistentCustomerThrows() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();

        assertThatThrownBy(() ->
            ingestion.ingest(new RewardRedeemed("nonexistent", 1, baseTime))
        ).isInstanceOf(IllegalArgumentException.class)
         .hasMessageContaining("Insufficient points");
    }

    @Test
    void veryLargePointsValue() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        long largeAmount = Long.MAX_VALUE / 2;

        ingestion.ingest(new RewardEarned("cust", largeAmount, baseTime));
        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("cust", baseTime);

        assertThat(buckets).hasSize(1);
        assertThat(buckets.get(0).points()).isEqualTo(largeAmount);
    }

    @Test
    void bucketsAtExactExpirationBoundary() {
        Duration window = Duration.ofDays(30);
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", window, "");
        EventIngestionService ingestion = cfg.getIngestionService();

        Instant now = baseTime;
        Instant exactlyAtBoundary = now.minus(window);

        ingestion.ingest(new RewardEarned("cust", 100, exactlyAtBoundary));

        // At exact boundary (30 days before now), bucket should NOT be expired
        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("cust", now);
        assertThat(buckets).hasSize(1);
        assertThat(buckets.get(0).points()).isEqualTo(100);
    }

    @Test
    void bucketsOneSecondPastBoundary() {
        Duration window = Duration.ofDays(30);
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", window, "");
        EventIngestionService ingestion = cfg.getIngestionService();

        Instant now = baseTime;
        Instant oneSecondPastBoundary = now.minus(window).minusSeconds(1);

        ingestion.ingest(new RewardEarned("cust", 100, oneSecondPastBoundary));

        // One second past boundary, bucket SHOULD be expired
        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("cust", now);
        assertThat(buckets).isEmpty();
    }

    @Test
    void multipleRedemptionsFromSingleBucket() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();

        ingestion.ingest(new RewardEarned("cust", 300, baseTime));

        // Multiple redemptions
        ingestion.ingest(new RewardRedeemed("cust", 100, baseTime.plusSeconds(1)));
        ingestion.ingest(new RewardRedeemed("cust", 100, baseTime.plusSeconds(2)));
        ingestion.ingest(new RewardRedeemed("cust", 100, baseTime.plusSeconds(3)));

        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("cust", baseTime.plusSeconds(3));
        assertThat(buckets).isEmpty();
    }

    @Test
    void earnAfterExpiration() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();

        // Earn old points
        Instant oldTime = baseTime.minus(Duration.ofDays(40));
        ingestion.ingest(new RewardEarned("cust", 100, oldTime));

        // Earn new points
        Instant newTime = baseTime;
        List<RewardBucket> buckets = cfg.getEngine().getActiveBuckets("cust", newTime);

        // Only new points should be active (old expired)
        assertThat(buckets).isEmpty();

        // Now earn new
        ingestion.ingest(new RewardEarned("cust", 50, newTime));
        buckets = cfg.getEngine().getActiveBuckets("cust", newTime);
        assertThat(buckets).hasSize(1);
        assertThat(buckets.get(0).points()).isEqualTo(50);
    }
}

