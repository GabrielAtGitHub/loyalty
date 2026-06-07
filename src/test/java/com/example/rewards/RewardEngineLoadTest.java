package com.example.rewards;

import com.example.rewards.config.RewardConfiguration;
import com.example.rewards.domain.RewardEarned;
import com.example.rewards.domain.RewardRedeemed;
import com.example.rewards.ingestion.EventIngestionService;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.*;

public class RewardEngineLoadTest {

    @Test
    void handleLargeNumberOfCustomers() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        Instant now = Instant.parse("2026-06-01T00:00:00Z");

        // 100 customers, 100 earn events each = 10,000 events total
        int numCustomers = 100;
        int eventsPerCustomer = 100;

        long startMs = System.currentTimeMillis();

        for (int c = 0; c < numCustomers; c++) {
            String customer = "customer-" + c;
            for (int i = 0; i < eventsPerCustomer; i++) {
                Instant earnTime = now.plus(Duration.ofSeconds(i));
                ingestion.ingest(new RewardEarned(customer, 10, earnTime));
            }
        }

        long elapsedMs = System.currentTimeMillis() - startMs;

        // Should complete in reasonable time (< 5 seconds for 10k events)
        assertThat(elapsedMs).isLessThan(5000L);
        System.out.println("Processed " + (numCustomers * eventsPerCustomer) + " events in " + elapsedMs + " ms");
    }

    @Test
    void handleLargeNumberOfBucketsPerCustomer() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        Instant now = Instant.parse("2026-06-01T00:00:00Z");
        String customer = "bulk-customer";

        // 1000 buckets (earn events) for a single customer
        int numBuckets = 1000;

        long startMs = System.currentTimeMillis();

        for (int i = 0; i < numBuckets; i++) {
            Instant earnTime = now.plus(Duration.ofSeconds(i));
            ingestion.ingest(new RewardEarned(customer, 10, earnTime));
        }

        long elapsedMs = System.currentTimeMillis() - startMs;

        // Should complete in reasonable time (< 2 seconds for 1000 events)
        assertThat(elapsedMs).isLessThan(2000L);

        // Query and redeem against many buckets
        long startRedeemMs = System.currentTimeMillis();
        ingestion.ingest(new RewardRedeemed(customer, 5000, now.plus(Duration.ofSeconds(numBuckets))));
        long redeemElapsedMs = System.currentTimeMillis() - startRedeemMs;

        // Redemption across 1000 buckets should be fast (< 1 second)
        assertThat(redeemElapsedMs).isLessThan(1000L);
        System.out.println("Ingested " + numBuckets + " buckets in " + elapsedMs + " ms, redeemed 5000 points in " + redeemElapsedMs + " ms");
    }

    @Test
    void handleHighVolumeRedemptionSequence() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        Instant now = Instant.parse("2026-06-01T00:00:00Z");
        String customer = "heavy-redeemer";

        // 100 earn events
        for (int i = 0; i < 100; i++) {
            ingestion.ingest(new RewardEarned(customer, 100, now.plus(Duration.ofSeconds(i))));
        }

        // 50 redemptions
        long startMs = System.currentTimeMillis();
        for (int i = 0; i < 50; i++) {
            Instant redeemTime = now.plus(Duration.ofSeconds(100 + i));
            ingestion.ingest(new RewardRedeemed(customer, 200, redeemTime));
        }
        long elapsedMs = System.currentTimeMillis() - startMs;

        // All redemptions should complete in < 1 second
        assertThat(elapsedMs).isLessThan(1000L);
        System.out.println("Completed 50 redemptions in " + elapsedMs + " ms");
    }

    @Test
    void expirationScalesWithBucketCount() {
        RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
        EventIngestionService ingestion = cfg.getIngestionService();
        Instant now = Instant.parse("2026-06-30T00:00:00Z");
        String customer = "expiration-test";

        // Create 500 expired buckets
        Instant expiredTime = now.minus(Duration.ofDays(40));
        for (int i = 0; i < 500; i++) {
            ingestion.ingest(new RewardEarned(customer, 10, expiredTime.plus(Duration.ofSeconds(i))));
        }

        // Trigger expiration by querying balance
        long startMs = System.currentTimeMillis();
        ingestion.ingest(new RewardEarned(customer, 1, now));
        long elapsedMs = System.currentTimeMillis() - startMs;

        // Expiration and new earn should complete quickly (< 500ms)
        assertThat(elapsedMs).isLessThan(500L);
        System.out.println("Expired 500 buckets in " + elapsedMs + " ms");
    }
}

