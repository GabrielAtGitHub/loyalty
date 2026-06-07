package com.example.rewards.domain;

import java.time.Instant;

/**
 * Immutable bucket representing a tranche of reward points earned at a specific instant.
 *
 * The rewards system uses a bucket-based ledger: each earn event creates a bucket, and
 * buckets are consumed FIFO (oldest earnedAt first) during redemption. Buckets support
 * partial consumption: if a bucket has 100 points and 60 are redeemed, the bucket is
 * updated to 40 points.
 *
 * Invariants:
 * - points must be non-negative (zero is allowed but unusual)
 * - earnedAt must not be null and is immutable
 * - Points in a bucket are fully fungible: any point can satisfy any redemption
 * - The earnedAt timestamp is used for ordering (FIFO) and expiration (time-window based)
 * - Empty buckets (points == 0) are removed from storage by the engine
 *
 * Bucket Lifecycle:
 * 1. Created when a RewardEarned event is ingested (points > 0, earnedAt = event.earnedAt)
 * 2. Active until either:
 *    a) Redeemed (fully or partially)
 *    b) Expired (earnedAt < now - expirationWindow)
 * 3. Removed when empty (points == 0) or expired
 *
 * FIFO Semantics:
 * Buckets are ordered by earnedAt (ascending). During redemption, the engine iterates
 * through active buckets in ascending earnedAt order, consuming points from oldest to
 * newest. This ensures fair, predictable point expiration.
 *
 * @param points the number of reward points in this bucket (non-negative)
 * @param earnedAt the UTC instant when these points were originally earned
 */
public record RewardBucket(long points, Instant earnedAt) {
}

