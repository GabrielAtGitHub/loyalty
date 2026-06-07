package com.example.rewards.expiration;

import com.example.rewards.domain.RewardBucket;
import com.example.rewards.domain.RewardExpired;
import com.example.rewards.storage.RewardStorage;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Expiration service implementing event-driven, deterministic bucket expiration.
 *
 * This service encapsulates the time-window-based expiration rule:
 * A bucket expires when: earnedAt < (now - expirationWindow)
 *
 * Key Characteristics:
 * - Deterministic: expiration is a pure function of earnedAt and expirationWindow
 * - Event-driven: expiration is not a background task; it runs synchronously before operations
 * - Auditable: every expired bucket produces a RewardExpired event (event-sourced history)
 * - Transparent: the engine calls this service before every business operation
 *
 * Design Rationale:
 * Event-driven expiration (vs. background sweeper) has several advantages:
 * - Simpler concurrency model (no background threads)
 * - Deterministic: expiration happens exactly when a customer is accessed
 * - Efficient: avoids unnecessary cleanup of buckets that are never used
 * - Auditable: RewardExpired events capture exactly when expiration occurred
 *
 * Time-Window Semantics:
 * - expirationWindow is typically 30 days (Duration.ofDays(30))
 * - At instant T, a bucket earned at time (T - 30 days - 1 second) expires
 * - At instant T, a bucket earned at time (T - 30 days) does NOT expire (boundary is exclusive)
 * - This ensures fairness: customers with exactly 30-day expiration windows get the full 30 days
 *
 * @see com.example.rewards.engine.RewardEngine for integration point
 */
public class EventDrivenExpirationService {
    private final RewardStorage storage;
    private final Duration expirationWindow;

    /**
     * Initialize the expiration service.
     *
     * @param storage the storage provider to use for querying and deleting buckets
     * @param expirationWindow the time window after which buckets expire (typically Duration.ofDays(30))
     */
    public EventDrivenExpirationService(RewardStorage storage, Duration expirationWindow) {
        this.storage = storage;
        this.expirationWindow = expirationWindow;
    }

    /**
     * Run expiration for a specific customer at a given instant.
     *
     * Expiration Logic:
     * 1. Calculate cutoff = now - expirationWindow
     * 2. Query storage for all buckets with earnedAt < cutoff
     * 3. For each expired bucket:
     *    a. Delete it from storage
     *    b. Emit a RewardExpired event
     * 4. Return the list of emitted events
     *
     * Event Semantics:
     * Each RewardExpired event captures:
     * - customerId: the affected customer
     * - points: the number of points that expired
     * - earnedAt: when the points were originally earned
     * - expiredAt: when the expiration check was performed (now)
     *
     * The system records all RewardExpired events, so the complete history
     * of expiration is auditable.
     *
     * Idempotency & State:
     * This method modifies storage (deletes buckets) and returns events.
     * If called twice with the same parameters, the second call finds no
     * expired buckets (they were already deleted) and returns an empty list.
     *
     * @param customerId the customer for whom to run expiration
     * @param now the current instant (usually Instant.now(), parameterized for testing)
     * @return list of RewardExpired events emitted (may be empty if no buckets expired)
     */
    public List<RewardExpired> expireForCustomer(String customerId, Instant now) {
        // Calculate the cutoff: buckets older than this are expired
        // earnedAt < cutoff means the bucket has existed for > expirationWindow
        Instant cutoff = now.minus(expirationWindow);

        // Query storage for expired buckets
        List<RewardBucket> expiredBuckets = storage.loadExpiredBuckets(customerId, cutoff);

        // Emit an event for each expired bucket and delete it
        List<RewardExpired> events = new ArrayList<>();
        for (RewardBucket b : expiredBuckets) {
            // Delete the bucket (this is the side effect)
            storage.deleteBucket(customerId, b.earnedAt());

            // Create and record the expiration event
            events.add(new RewardExpired(customerId, b.points(), b.earnedAt(), now));
        }

        return events;
    }
}

