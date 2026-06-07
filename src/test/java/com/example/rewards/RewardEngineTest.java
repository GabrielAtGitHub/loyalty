package com.example.rewards;

import com.example.rewards.domain.*;
import com.example.rewards.engine.RewardEngine;
import com.example.rewards.expiration.EventDrivenExpirationService;
import com.example.rewards.ingestion.EventIngestionService;
import com.example.rewards.storage.InMemoryRewardStorage;
import com.example.rewards.storage.RewardStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class RewardEngineTest {
    private RewardStorage storage;
    private EventDrivenExpirationService expirationService;
    private RewardEngine engine;
    private EventIngestionService ingestion;

    private final Instant now = Instant.parse("2026-06-01T00:00:00Z");

    @BeforeEach
    void setUp() {
        storage = new InMemoryRewardStorage();
        expirationService = new EventDrivenExpirationService(storage, Duration.ofDays(30));
        engine = new RewardEngine(storage, expirationService);
        ingestion = new EventIngestionService(engine);
    }

    @Test
    void earnCreatesBucket() {
        RewardEarned e = new RewardEarned("cust-1", 100, now);
        List<RewardEvent> emitted = ingestion.ingest(e);
        // No buckets to expire, so only the earn event should be emitted
        assertEquals(1, emitted.size());
        assertEquals(RewardEarned.class, emitted.get(0).getClass());

        List<RewardBucket> buckets = storage.loadBuckets("cust-1");
        assertEquals(1, buckets.size());
        assertEquals(100, buckets.get(0).points());
        assertEquals(now, buckets.get(0).earnedAt());
    }

    @Test
    void expirationRunsBeforeEarnAndEmitsEvent() {
        // existing expired bucket (40 days old)
        Instant old = now.minus(Duration.ofDays(40));
        storage.putBucket("cust-2", new RewardBucket(100, old));

        RewardEarned e = new RewardEarned("cust-2", 50, now);
        List<RewardEvent> emitted = ingestion.ingest(e);

        // should emit an expiration event then the earn event
        assertEquals(2, emitted.size());
        assertEquals(RewardExpired.class, emitted.get(0).getClass());
        assertEquals(RewardEarned.class, emitted.get(1).getClass());

        // expired bucket removed
        List<RewardBucket> buckets = storage.loadBuckets("cust-2");
        assertEquals(1, buckets.size());
        assertEquals(50, buckets.get(0).points());
    }

    @Test
    void redeemConsumesFifoAndAllowsPartialConsumption() {
        Instant t1 = now.minus(Duration.ofDays(10));
        Instant t2 = now.minus(Duration.ofDays(5));
        storage.putBucket("cust-3", new RewardBucket(100, t1));
        storage.putBucket("cust-3", new RewardBucket(50, t2));

        RewardRedeemed redeem = new RewardRedeemed("cust-3", 120, now.plusSeconds(1));
        List<RewardEvent> emitted = ingestion.ingest(redeem);
        // should emit only the redeem event (no expiration)
        assertEquals(1, emitted.size());
        assertEquals(RewardRedeemed.class, emitted.get(0).getClass());

        List<RewardBucket> buckets = storage.loadBuckets("cust-3");
        // t1 (100) consumed entirely, t2 reduced from 50 -> 30
        assertEquals(1, buckets.size());
        assertEquals(30, buckets.get(0).points());
        assertEquals(t2, buckets.get(0).earnedAt());
    }

    @Test
    void redeemInsufficientThrows() {
        storage.putBucket("cust-4", new RewardBucket(20, now.minusSeconds(10)));
        RewardRedeemed redeem = new RewardRedeemed("cust-4", 50, now);
        assertThrows(IllegalArgumentException.class, () -> ingestion.ingest(redeem));
    }

    @Test
    void getActiveBucketsExpiresFirst() {
        Instant old = now.minus(Duration.ofDays(40));
        Instant valid = now.minus(Duration.ofDays(5));
        storage.putBucket("cust-5", new RewardBucket(10, old));
        storage.putBucket("cust-5", new RewardBucket(20, valid));

        List<RewardBucket> active = engine.getActiveBuckets("cust-5", now);
        assertEquals(1, active.size());
        assertEquals(20, active.get(0).points());
    }

    @Test
    void inMemoryLoadExpiredBucketsWorks() {
        Instant old = now.minus(Duration.ofDays(40));
        Instant cutoff = now.minus(Duration.ofDays(30));
        storage.putBucket("cust-6", new RewardBucket(5, old));
        storage.putBucket("cust-6", new RewardBucket(15, now));

        List<RewardBucket> expired = storage.loadExpiredBuckets("cust-6", cutoff);
        assertEquals(1, expired.size());
        assertEquals(5, expired.get(0).points());
    }
}

