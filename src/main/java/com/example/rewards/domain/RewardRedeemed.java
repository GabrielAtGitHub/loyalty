package com.example.rewards.domain;

import java.time.Instant;

/**
 * Immutable event representing redeemed reward points.
 *
 * When a customer redeems points, this event is created and ingested into the system.
 * It represents a historical fact: on a given instant, a specific customer redeemed
 * a specific number of points.
 *
 * Invariants:
 * - customerId must not be null or empty
 * - points must be positive (the amount redeemed)
 * - redeemedAt must not be null and represents the UTC instant the redemption occurred
 * - The system must have sufficient active (non-expired) points available to fulfill the redemption
 * - If insufficient points exist, the system throws IllegalArgumentException and the state is unchanged (idempotent failure)
 *
 * Redemption Semantics:
 * When a redeem event is processed, the {@link com.example.rewards.engine.RewardEngine} consumes
 * reward buckets in FIFO order (oldest earnedAt first). Partial bucket consumption is allowed:
 * if a bucket has 100 points and 60 are needed, a new bucket with 40 points is stored, and
 * the bucket is marked as consumed.
 *
 * @param customerId the unique identifier for the customer redeeming points
 * @param points the number of points to redeem (must be positive and available)
 * @param redeemedAt the instant (in UTC) when the redemption occurred
 */
public record RewardRedeemed(String customerId, long points, Instant redeemedAt) implements RewardEvent {
}

