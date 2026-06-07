package com.example.rewards.storage;

import com.example.rewards.domain.RewardBucket;

import java.time.Instant;
import java.util.List;

/**
 * Storage Provider Interface (SPI) for reward buckets.
 *
 * This interface defines the contract for storing and retrieving reward buckets.
 * Implementations are purely data persistence layers: they do NOT contain business logic
 * such as redemption rules, expiration checks, or event emission.
 *
 * Architectural Principle:
 * Storage is separated from business logic. The engine ({@link com.example.rewards.engine.RewardEngine})
 * uses storage as a simple Key-Value abstraction. All business rules (FIFO consumption,
 * expiration windows, event routing) live in the engine, not in storage.
 *
 * Implementation Notes:
 * - Implementations must be thread-safe (multiple threads may call storage methods concurrently)
 * - Implementations should support efficient range scans by customerId
 * - No transactions or batching guarantees; implementations are free to optimize for their backend
 *
 * @see com.example.rewards.storage.InMemoryRewardStorage
 * @see com.example.rewards.storage.RocksDbRewardStorage
 */
public interface RewardStorage {

    /**
     * Store a single reward bucket for a customer.
     *
     * If a bucket with the same earnedAt already exists, it is overwritten.
     * This is used to create new buckets on earn events and to update buckets
     * during partial redemption (reducing points in an existing bucket).
     *
     * @param customerId the unique customer identifier (never null)
     * @param bucket the reward bucket to store (never null)
     * @throws IllegalArgumentException if customerId or bucket is invalid
     */
    void putBucket(String customerId, RewardBucket bucket);

    /**
     * Load all active buckets for a customer, ordered by earnedAt (ascending).
     *
     * Returns buckets in ascending earnedAt order to support FIFO consumption during
     * redemption: callers iterate through the list consuming points from first to last.
     *
     * Returns an empty list if the customer has no buckets.
     * Does NOT filter out expired buckets; expiration is handled by the engine.
     *
     * @param customerId the unique customer identifier (never null)
     * @return list of buckets in ascending earnedAt order, or empty list if none
     */
    List<RewardBucket> loadBuckets(String customerId);

    /**
     * Delete a single bucket by customerId and earnedAt timestamp.
     *
     * This is used when a bucket is fully redeemed or expired.
     * If no bucket exists with the given earnedAt, this method is idempotent
     * (no error is thrown).
     *
     * @param customerId the unique customer identifier (never null)
     * @param earnedAt the UTC instant identifying the bucket to delete
     */
    void deleteBucket(String customerId, Instant earnedAt);

    /**
     * Load all buckets for a customer that were earned before a cutoff instant.
     *
     * Used by the expiration service to find buckets that should expire based on a
     * time-window constraint: earnedAt < cutoff means the bucket is expired.
     *
     * Returns buckets in no specific order (expiration order doesn't matter for deletion).
     * Returns an empty list if no buckets are older than cutoff.
     *
     * @param customerId the unique customer identifier (never null)
     * @param cutoff the instant representing the expiration boundary (now - expirationWindow)
     * @return list of buckets with earnedAt < cutoff, or empty list if none
     */
    List<RewardBucket> loadExpiredBuckets(String customerId, Instant cutoff);
}

