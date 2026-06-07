package com.example.rewards.storage;

import com.example.rewards.domain.RewardBucket;
import org.rocksdb.Options;
import org.rocksdb.RocksDB;
import org.rocksdb.RocksIterator;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * RocksDB-backed implementation of RewardStorage.
 *
 * RocksDB is an embedded key-value store optimized for fast, concurrent writes and
 * efficient range scans. This implementation provides durable, production-grade storage
 * for reward buckets.
 *
 * Key Format (Lexicographically Sortable):
 * Keys are formatted as: "{customerId}|{%020d(epochMillis)}"
 * Example: "customer-123|00000000001748774400000"
 *
 * Design rationale:
 * - customerId first allows efficient lookup by customer (prefix scan)
 * - epochMillis with zero-padding ensures lexicographic ordering matches chronological ordering
 * - Pipe separator provides clear demarcation and is not a valid character in customerId
 * - Lexicographic ordering means RocksDB iterators naturally return buckets in FIFO order (oldest first)
 *
 * Value Format (Simple, no serialization library):
 * Values are stored as: "{points};{epochMillis}"
 * Example: "10000;1748774400000"
 * Rationale: Simple, human-readable, requires no external dependencies.
 *
 * Concurrency:
 * RocksDB is thread-safe. Multiple threads can call loadBuckets(), putBucket(), etc.
 * concurrently without external synchronization.
 *
 * Lifecycle:
 * Constructor calls RocksDB.loadLibrary() (static, one-time load of native library).
 * Instance holds a reference to the RocksDB instance. Implement Closeable to support
 * try-with-resources cleanup.
 *
 * Production Considerations:
 * - Requires RocksDB native library for the platform (loaded at construction)
 * - Single JVM process can access the DB (not distributed)
 * - Backups recommended for production deployments
 * - Tuning options (block cache, compression) available via Options
 *
 * @see RocksDbRewardStorage#key(String, long) for key format explanation
 */
public class RocksDbRewardStorage implements RewardStorage, Closeable {
    static {
        // Load the native RocksDB library once (static initializer)
        RocksDB.loadLibrary();
    }

    private final RocksDB db;

    /**
     * Initialize RocksDB storage at the given path.
     *
     * Opens (or creates if missing) a RocksDB instance at the specified directory path.
     * If the directory does not exist, RocksDB creates it.
     *
     * Throws: RuntimeException if RocksDB fails to open (invalid path, permission issues, etc.)
     *
     * @param path the file system path where RocksDB data is stored (creates if missing)
     */
    public RocksDbRewardStorage(String path) {
        try {
            Options options = new Options().setCreateIfMissing(true);
            db = RocksDB.open(options, path);
        } catch (Exception e) {
            throw new RuntimeException("Failed to open RocksDB at " + path, e);
        }
    }

    /**
     * Generate a lexicographically sortable key for a bucket.
     *
     * Format: "{customerId}|{%020d(epochMillis)}"
     *
     * Key properties:
     * - Prefix scan by customerId allows efficient customer lookup
     * - Zero-padded epochMillis ensures lexicographic order = chronological order
     * - Pipe separator prevents collisions (customerId cannot contain pipe)
     *
     * Example:
     * - customer "alice", time 2026-06-01 00:00:00 UTC (1748774400000 ms)
     * - Key: "alice|00000000001748774400000"
     *
     * @param customerId the customer identifier
     * @param epochMillis the bucket's earnedAt time in milliseconds since epoch
     * @return lexicographically sortable key
     */
    private static String key(String customerId, long epochMillis) {
        return customerId + "|" + String.format("%020d", epochMillis);
    }

    /**
     * Store a bucket by key = "{customerId}|{epochMillis}" and value = "{points};{epochMillis}".
     *
     * If a bucket with the same customerId and earnedAt exists, it is overwritten
     * (idempotent update).
     *
     * @param customerId the customer identifier
     * @param bucket the bucket to store
     * @throws RuntimeException if RocksDB write fails
     */
    @Override
    public void putBucket(String customerId, RewardBucket bucket) {
        String k = key(customerId, bucket.earnedAt().toEpochMilli());
        String v = bucket.points() + ";" + bucket.earnedAt().toEpochMilli();
        try {
            db.put(k.getBytes(StandardCharsets.UTF_8), v.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Load all buckets for a customer in FIFO order (ascending by earnedAt).
     *
     * Algorithm:
     * 1. Seek to key with prefix = "{customerId}|" (smallest such key)
     * 2. Iterate through all keys matching the prefix
     * 3. Collect buckets until we reach a key that doesn't match the prefix
     * 4. Parse each value back into RewardBucket
     *
     * RocksDB iterators are efficient; this is a single prefix scan with no full table scan.
     *
     * @param customerId the customer identifier
     * @return list of buckets in ascending earnedAt order
     */
    @Override
    public List<RewardBucket> loadBuckets(String customerId) {
        String prefix = customerId + "|";
        List<RewardBucket> list = new ArrayList<>();
        try (RocksIterator it = db.newIterator()) {
            it.seek(prefix.getBytes(StandardCharsets.UTF_8));
            while (it.isValid()) {
                String k = new String(it.key(), StandardCharsets.UTF_8);
                // Stop if key no longer matches prefix (we've moved to a different customer)
                if (!k.startsWith(prefix)) break;
                String v = new String(it.value(), StandardCharsets.UTF_8);
                String[] parts = v.split(";");
                long points = Long.parseLong(parts[0]);
                long epoch = Long.parseLong(parts[1]);
                list.add(new RewardBucket(points, Instant.ofEpochMilli(epoch)));
                it.next();
            }
        }
        return list;
    }

    /**
     * Delete a bucket identified by customerId and earnedAt.
     *
     * Constructs the key and deletes it from RocksDB.
     * If the key doesn't exist, deletion is idempotent (no error).
     *
     * @param customerId the customer identifier
     * @param earnedAt the bucket's earned instant
     * @throws RuntimeException if RocksDB delete fails
     */
    @Override
    public void deleteBucket(String customerId, Instant earnedAt) {
        String k = key(customerId, earnedAt.toEpochMilli());
        try {
            db.delete(k.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Load all buckets earned before a cutoff instant.
     *
     * Used to find expired buckets. Iterates through all customer buckets,
     * filtering those with earnedAt < cutoff.
     *
     * Note: This is a linear scan of all customer buckets (not a range-optimized query
     * on earnedAt alone, since keys are prefixed by customerId). For a small number
     * of buckets per customer, this is efficient.
     *
     * @param customerId the customer identifier
     * @param cutoff the expiration boundary (now - expirationWindow)
     * @return list of buckets with earnedAt < cutoff
     */
    @Override
    public List<RewardBucket> loadExpiredBuckets(String customerId, Instant cutoff) {
        List<RewardBucket> all = loadBuckets(customerId);
        List<RewardBucket> expired = new ArrayList<>();
        for (RewardBucket b : all) {
            if (b.earnedAt().isBefore(cutoff)) expired.add(b);
        }
        return expired;
    }

    /**
     * Close the RocksDB instance, releasing all resources (file handles, native memory).
     *
     * After calling close(), the instance is unusable. Recommended to call this
     * during application shutdown or via try-with-resources.
     *
     * @throws Exception if RocksDB close fails (rare)
     */
    @Override
    public void close() {
        db.close();
    }
}

