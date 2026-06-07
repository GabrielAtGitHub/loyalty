package com.example.rewards.storage;

import com.example.rewards.domain.RewardBucket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.*;

public class RocksDbRewardStorageTest {

    @Test
    void rocksDbBasicOperations(@TempDir Path tempDir) {
        String dbPath = tempDir.resolve("rocksdb").toAbsolutePath().toString();
        RocksDbRewardStorage storage;
        try {
            storage = new RocksDbRewardStorage(dbPath);
        } catch (Throwable t) {
            // Skip test if RocksDB native library is not available on this platform
            assumeTrue(false, "RocksDB not available: " + t.getMessage());
            return;
        }

        try (RocksDbRewardStorage s = storage) {
            Instant t1 = Instant.parse("2026-01-01T00:00:00Z");
            s.putBucket("r1", new RewardBucket(10, t1));

            List<RewardBucket> buckets = s.loadBuckets("r1");
            assertEquals(1, buckets.size());
            assertEquals(10, buckets.get(0).points());

            // expired load
            List<RewardBucket> expired = s.loadExpiredBuckets("r1", Instant.parse("2027-01-01T00:00:00Z"));
            assertEquals(1, expired.size());

            s.deleteBucket("r1", t1);
            assertTrue(s.loadBuckets("r1").isEmpty());
        }
    }
}

