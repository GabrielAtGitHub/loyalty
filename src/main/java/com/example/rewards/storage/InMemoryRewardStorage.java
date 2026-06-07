package com.example.rewards.storage;

import com.example.rewards.domain.RewardBucket;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NavigableMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * In-memory implementation of RewardStorage using Java concurrency utilities.
 *
 * Storage Structure:
 * - Outer map: ConcurrentHashMap[customerId -> NavigableMap]
 * - Inner map: ConcurrentSkipListMap[epochMillis -> RewardBucket]
 *
 * The inner NavigableMap (ConcurrentSkipListMap) is sorted by bucket earnedAt (in milliseconds),
 * allowing efficient range queries and ordered iteration (for FIFO consumption).
 *
 * Concurrency:
 * - Thread-safe via ConcurrentHashMap and ConcurrentSkipListMap
 * - Multiple threads can call storage methods concurrently without external synchronization
 * - Each customer's map is independent; no cross-customer contention
 *
 * Use Cases:
 * - Development and testing (no external dependencies)
 * - Integration tests with deterministic storage behavior
 * - Short-lived in-memory ledgers where persistence is not required
 *
 * Trade-offs:
 * - All data lost on JVM shutdown (no durability)
 * - Memory usage grows unbounded (no automatic cleanup)
 * - Single-process only (no distributed read/write)
 *
 * @see InMemoryRewardStorage#loadBuckets(String) for FIFO ordering semantics
 */
public class InMemoryRewardStorage implements RewardStorage {
    /**
     * Outer map: customer ID -> customer's bucket map.
     * Customer maps are lazily created on first putBucket for that customer.
     * Inner maps are NavigableMap to maintain FIFO ordering by earnedAt.
     */
    private final ConcurrentMap<String, NavigableMap<Long, RewardBucket>> store = new ConcurrentHashMap<>();

    /**
     * Store a bucket for a customer.
     *
     * If the customer has no map yet, one is created (lazily).
     * The bucket is keyed by earnedAt.toEpochMilli() to maintain time ordering.
     *
     * @param customerId the customer identifier
     * @param bucket the bucket to store (must not be null)
     */
    @Override
    public void putBucket(String customerId, RewardBucket bucket) {
        // computeIfAbsent: create customer map lazily on first use
        NavigableMap<Long, RewardBucket> map = store.computeIfAbsent(customerId, k -> new ConcurrentSkipListMap<>());
        // Store by earnedAt (as millis) to maintain sorted order (ascending by time)
        map.put(bucket.earnedAt().toEpochMilli(), bucket);
    }

    /**
     * Load all buckets for a customer in FIFO order (ascending by earnedAt).
     *
     * Returns a snapshot list. If the customer has no buckets, returns empty list.
     * Buckets are ordered by earnedAt ascending (oldest to newest), suitable for
     * FIFO consumption during redemption.
     *
     * @param customerId the customer identifier
     * @return list of buckets in ascending earnedAt order, or empty list
     */
    @Override
    public List<RewardBucket> loadBuckets(String customerId) {
        NavigableMap<Long, RewardBucket> map = store.get(customerId);
        if (map == null) return Collections.emptyList();
        // Return a new list in current sorted order (oldest to newest)
        return new ArrayList<>(map.values());
    }

    /**
     * Delete a bucket by customer and earnedAt timestamp.
     *
     * If no customer map exists or no bucket exists at that earnedAt,
     * this is a no-op (idempotent).
     *
     * @param customerId the customer identifier
     * @param earnedAt the instant identifying the bucket
     */
    @Override
    public void deleteBucket(String customerId, Instant earnedAt) {
        NavigableMap<Long, RewardBucket> map = store.get(customerId);
        if (map != null) {
            map.remove(earnedAt.toEpochMilli());
        }
    }

    /**
     * Load all buckets earned before a cutoff instant (earnedAt < cutoff).
     *
     * Used to find expired buckets. Returns buckets in no specific order
     * (since order doesn't matter for bulk expiration deletion).
     *
     * Implementation note:
     * - headMap(cutoffMillis, false) returns all entries with key < cutoff (exclusive upper bound)
     * - This represents earnedAt < (now - expirationWindow), triggering expiration
     *
     * @param customerId the customer identifier
     * @param cutoff the expiration cutoff instant (now - expirationWindow)
     * @return list of buckets with earnedAt < cutoff, or empty list
     */
    @Override
    public List<RewardBucket> loadExpiredBuckets(String customerId, Instant cutoff) {
        NavigableMap<Long, RewardBucket> map = store.get(customerId);
        if (map == null) return Collections.emptyList();
        // headMap with false = exclusive upper bound; returns all entries < cutoff
        return new ArrayList<>(map.headMap(cutoff.toEpochMilli(), false).values());
    }
}

