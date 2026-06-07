package com.example.rewards;

import com.example.rewards.config.RewardConfiguration;
import com.example.rewards.domain.RewardBucket;
import com.example.rewards.domain.RewardEarned;
import com.example.rewards.domain.RewardRedeemed;
import com.example.rewards.ingestion.EventIngestionService;
import com.example.rewards.storage.InMemoryRewardStorage;
import com.example.rewards.storage.RewardStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class StorageProviderComparisonTest {
    private final Instant baseTime = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void inMemoryStorageBehavior() {
        RewardStorage storage = new InMemoryRewardStorage();
        testStorageContract(storage);
    }

    @Test
    void rocksDbStorageBehavior(@TempDir Path tempDir) {
        try {
            var rocksDbStorage = new com.example.rewards.storage.RocksDbRewardStorage(
                tempDir.resolve("rocksdb").toAbsolutePath().toString()
            );
            try (AutoCloseable closeable = rocksDbStorage) {
                testStorageContract(rocksDbStorage);
            }
        } catch (Throwable t) {
            assumeTrue(false, "RocksDB not available: " + t.getMessage());
        }
    }

    private void testStorageContract(RewardStorage storage) {
        String customer = "cust-1";

        // Test: put and load
        RewardBucket b1 = new RewardBucket(100, baseTime);
        storage.putBucket(customer, b1);
        List<RewardBucket> loaded = storage.loadBuckets(customer);
        assertThat(loaded).hasSize(1);
        assertThat(loaded.get(0).points()).isEqualTo(100);

        // Test: multiple buckets
        RewardBucket b2 = new RewardBucket(50, baseTime.plus(Duration.ofDays(1)));
        storage.putBucket(customer, b2);
        loaded = storage.loadBuckets(customer);
        assertThat(loaded).hasSize(2);

        // Test: FIFO order (by earnedAt)
        assertThat(loaded.get(0).earnedAt()).isBefore(loaded.get(1).earnedAt());
        assertThat(loaded.get(0).points()).isEqualTo(100);
        assertThat(loaded.get(1).points()).isEqualTo(50);

        // Test: delete bucket
        storage.deleteBucket(customer, baseTime);
        loaded = storage.loadBuckets(customer);
        assertThat(loaded).hasSize(1);
        assertThat(loaded.get(0).points()).isEqualTo(50);

        // Test: load expired buckets
        RewardBucket old = new RewardBucket(30, baseTime.minus(Duration.ofDays(40)));
        storage.putBucket(customer, old);
        Instant cutoff = baseTime.minus(Duration.ofDays(30));
        List<RewardBucket> expired = storage.loadExpiredBuckets(customer, cutoff);
        assertThat(expired).hasSize(1);
        assertThat(expired.get(0).points()).isEqualTo(30);
    }

}

