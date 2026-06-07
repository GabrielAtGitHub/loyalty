package com.example.rewards;

import com.example.rewards.config.RewardConfiguration;
import com.example.rewards.domain.*;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Demo application showcasing the event-sourced rewards system.
 *
 * The application demonstrates:
 * 1. Earning points (creating earn events and buckets)
 * 2. Balance queries (with automatic expiration handling)
 * 3. Redemption (FIFO consumption of buckets)
 * 4. Expiration (automatic cleanup of old buckets based on time windows)
 * 5. Event emission (audit trail of all system changes)
 *
 * Flow:
 * - Configure the system (choose storage provider: in-memory or RocksDB)
 * - Earn points at various times
 * - Query balance (shows active buckets)
 * - Redeem points (consumes FIFO)
 * - Observe expiration (old buckets are automatically removed)
 *
 * Key Observations:
 * - All changes are represented as immutable events
 * - Expiration runs transparently based on time windows
 * - FIFO consumption ensures fair point allocation
 * - Events can be replayed or audited for complete history
 *
 * Configuration:
 * The storage provider can be selected via system properties:
 * - -Drewards.storage=inmemory (default: in-memory storage, no persistence)
 * - -Drewards.storage=rocksdb (RocksDB backend, durable)
 * - -Drewards.expiration.days=30 (override expiration window, default 30 days)
 * - -Drewards.rocks.path=./rocksdb-data (RocksDB file location)
 */
public class App {
    /**
     * Entry point for the demo application.
     *
     * Demonstrates:
     * 1. Configuration setup with pluggable storage
     * 2. Earning points at different times (40 days ago vs. today)
     * 3. Querying active buckets (expired buckets filtered out)
     * 4. Redemption (FIFO consumption with partial bucket updates)
     * 5. Final state after all operations
     *
     * Expected output:
     * - Earn events printed
     * - Expiration events (for old points)
     * - Redemption events
     * - Final bucket list
     *
     * @param args command-line arguments (unused; configuration via system properties)
     */
    public static void main(String[] args) {
        // Load configuration from system properties
        // Example: java App -Drewards.storage=inmemory
        String storage = System.getProperty("rewards.storage", "inmemory");
        Duration expirationWindow = Duration.ofDays(Long.parseLong(System.getProperty("rewards.expiration.days", "30")));
        String rocksPath = System.getProperty("rewards.rocks.path", "./rocksdb-data");

        System.out.println("=== Rewards System Demo ===");
        System.out.println("Storage: " + storage);
        System.out.println("Expiration Window: " + expirationWindow.toDays() + " days");
        System.out.println();

        // Initialize the system
        RewardConfiguration cfg = RewardConfiguration.defaultConfig(storage, expirationWindow, rocksPath);
        var ingestion = cfg.getIngestionService();
        String customer = "cust-123";

        Instant now = Instant.now();

        // Scenario 1: Earn old points (40 days ago, will expire in a 30-day window)
        System.out.println("Step 1: Earn 100 points 40 days ago (will expire if window is 30 days)");
        RewardEvent e1 = new RewardEarned(customer, 100, now.minus(Duration.ofDays(40)));
        List<RewardEvent> out1 = ingestion.ingest(e1);
        out1.forEach(ev -> System.out.println("  emitted: " + ev));

        // Scenario 2: Earn recent points (today)
        System.out.println("\nStep 2: Earn 50 points today");
        RewardEvent e2 = new RewardEarned(customer, 50, now);
        ingestion.ingest(e2).forEach(ev -> System.out.println("  emitted: " + ev));

        // Scenario 3: Query active buckets
        // Note: The 100-point bucket earned 40 days ago is expired and filtered out
        System.out.println("\nStep 3: Query active buckets (old buckets are expired)");
        List<RewardBucket> active = cfg.getEngine().getActiveBuckets(customer, now);
        System.out.println("  Active buckets count: " + active.size());
        active.forEach(b -> System.out.println("  bucket: " + b));

        // Scenario 4: Redeem points
        System.out.println("\nStep 4: Redeem 30 points");
        RewardEvent redeem = new RewardRedeemed(customer, 30, now.plusSeconds(1));
        ingestion.ingest(redeem).forEach(ev -> System.out.println("  emitted: " + ev));

        // Scenario 5: Final state
        System.out.println("\nStep 5: Final active buckets");
        List<RewardBucket> final_buckets = cfg.getEngine().getActiveBuckets(customer, now);
        System.out.println("  Final buckets count: " + final_buckets.size());
        long total = final_buckets.stream().mapToLong(RewardBucket::points).sum();
        System.out.println("  Total points: " + total);
        final_buckets.forEach(b -> System.out.println("  bucket: " + b));

        System.out.println("\nDemo complete.");
    }
}

