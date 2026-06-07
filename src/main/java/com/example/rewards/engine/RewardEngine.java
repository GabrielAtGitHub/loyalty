package com.example.rewards.engine;

import com.example.rewards.domain.*;
import com.example.rewards.expiration.EventDrivenExpirationService;
import com.example.rewards.storage.RewardStorage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Core reward engine: orchestrates all business logic for earning, redeeming, and querying points.
 *
 * Responsibilities:
 * 1. **Expiration Management**: Calls expiration service at the start of every operation
 * 2. **Earn Logic**: Creates new buckets when customers earn points
 * 3. **Redeem Logic**: Implements FIFO bucket consumption with partial bucket support
 * 4. **Query Logic**: Returns active (non-expired) buckets and their total
 *
 * Key Invariant:
 * Expiration always runs BEFORE applying the requested operation. This ensures that:
 * - Expired buckets are never consumed during redemption
 * - Balance queries reflect only non-expired points
 * - The system is deterministic and auditable
 *
 * Architectural Pattern:
 * The engine is the authoritative source of business logic. It uses storage (RewardStorage)
 * as a simple key-value abstraction and expiration service to track time-window rules.
 * All policy decisions live here; storage contains no business logic.
 *
 * @see EventDrivenExpirationService for expiration semantics
 * @see com.example.rewards.storage.RewardStorage for persistence abstraction
 */
public class RewardEngine {
    private final RewardStorage storage;
    private final EventDrivenExpirationService expirationService;

    /**
     * Initialize the engine with a storage provider and expiration service.
     *
     * @param storage the persistent bucket store
     * @param expirationService the expiration rule implementation
     */
    public RewardEngine(RewardStorage storage, EventDrivenExpirationService expirationService) {
        this.storage = storage;
        this.expirationService = expirationService;
    }

    /**
     * Process an earn event: create a new bucket and return emitted events.
     *
     * Execution Order:
     * 1. Run expiration for the customer (removes expired buckets, emits RewardExpired events)
     * 2. Create a new RewardBucket from the earn event
     * 3. Store the bucket
     * 4. Return a list of [RewardExpired...*, RewardEarned]
     *
     * The returned list includes:
     * - Zero or more RewardExpired events (if buckets expired)
     * - The input RewardEarned event
     *
     * @param event the earn event (customerId, points, earnedAt)
     * @return list of emitted events (expiration events + the earn event)
     * @throws IllegalArgumentException if event is invalid
     */
    public List<RewardEvent> earn(RewardEarned event) {
        Instant now = event.earnedAt();
        List<RewardEvent> out = new ArrayList<>();

        // 1. Run expiration FIRST
        out.addAll(expirationService.expireForCustomer(event.customerId(), now));

        // 2. Create and store a new bucket
        storage.putBucket(event.customerId(), new RewardBucket(event.points(), event.earnedAt()));

        // 3. Add the earn event to the output
        out.add(event);

        return out;
    }

    /**
     * Process a redeem event: consume buckets FIFO and return emitted events.
     *
     * Redemption Logic (FIFO with Partial Consumption):
     * 1. Run expiration FIRST (removes expired buckets)
     * 2. Check that sufficient active points exist (throw if not)
     * 3. Iterate through buckets in FIFO order (oldest earnedAt first)
     * 4. For each bucket:
     *    a. If bucket has enough points, consume them and update the bucket
     *    b. If bucket has more than enough, partially consume and create a new bucket with remainder
     *    c. If bucket has exactly the amount needed, delete the bucket
     * 5. Return the redeem event
     *
     * Error Handling:
     * If insufficient points are available, throws IllegalArgumentException.
     * This is an idempotent failure: storage is not modified, and the state remains unchanged.
     *
     * Partial Consumption Example:
     * - Buckets: [100 points, 50 points]
     * - Redeem: 120 points
     * - After:
     *   - First bucket (100) is fully consumed (deleted)
     *   - Second bucket is reduced to 30 points
     *   - Total remaining: 30 points
     *
     * @param event the redeem event (customerId, points, redeemedAt)
     * @return list of emitted events (expiration events + the redeem event)
     * @throws IllegalArgumentException if the customer has insufficient active points
     */
    public List<RewardEvent> redeem(RewardRedeemed event) {
        Instant now = event.redeemedAt();
        List<RewardEvent> out = new ArrayList<>();

        // 1. Run expiration FIRST
        out.addAll(expirationService.expireForCustomer(event.customerId(), now));

        // 2. Check sufficient points are available
        List<RewardBucket> buckets = storage.loadBuckets(event.customerId());
        long available = buckets.stream().mapToLong(RewardBucket::points).sum();
        if (available < event.points()) {
            throw new IllegalArgumentException("Insufficient points. Available=" + available + " requested=" + event.points());
        }

        // 3. Consume buckets FIFO
        long remaining = event.points();
        for (RewardBucket b : buckets) {
            if (remaining <= 0) break;

            if (b.points() <= remaining) {
                // Bucket is fully consumed: delete it
                storage.deleteBucket(event.customerId(), b.earnedAt());
                remaining -= b.points();
            } else {
                // Bucket is partially consumed: store the remainder
                long left = b.points() - remaining;
                storage.putBucket(event.customerId(), new RewardBucket(left, b.earnedAt()));
                remaining = 0;
            }
        }

        // 4. Add the redeem event to the output
        out.add(event);

        return out;
    }

    /**
     * Query the active (non-expired) buckets for a customer.
     *
     * Process:
     * 1. Run expiration FIRST (removes expired buckets, emits events internally)
     * 2. Return the remaining active buckets
     *
     * The returned list is in FIFO order (ascending earnedAt), which reflects
     * the order in which buckets will be consumed during redemption.
     *
     * Note: This method does not return the RewardExpired events emitted during expiration.
     * Use the engine within an ingestion service to capture all events if needed.
     *
     * @param customerId the customer identifier
     * @param now the current instant (usually Instant.now(), parameterized for testing)
     * @return list of active buckets in FIFO order (oldest to newest)
     */
    public List<RewardBucket> getActiveBuckets(String customerId, Instant now) {
        // 1. Run expiration FIRST (side effect: may delete expired buckets)
        expirationService.expireForCustomer(customerId, now);

        // 2. Return active buckets
        return storage.loadBuckets(customerId);
    }
}

