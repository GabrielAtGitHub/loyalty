package com.example.rewards.domain;

import java.time.Instant;

/**
 * Immutable event representing earned reward points.
 *
 * When a customer earns points, this event is created and ingested into the system.
 * It represents a historical fact that cannot be changed: on a given instant, a specific
 * customer earned a specific number of points.
 *
 * Invariants:
 * - customerId must not be null or empty
 * - points must be positive
 * - earnedAt must not be null and represents the UTC instant the points were earned
 * - This record is immutable; all fields are final and accessed via public accessors
 *
 * Event-Sourcing Semantics:
 * When earned, the system creates a {@link RewardBucket} with the same points and earnedAt.
 * Multiple earn events create multiple buckets, which are consumed FIFO during redemption.
 *
 * @param customerId the unique identifier for the customer earning points
 * @param points the number of points earned (must be positive)
 * @param earnedAt the instant (in UTC) when the points were earned
 */
public record RewardEarned(String customerId, long points, Instant earnedAt) implements RewardEvent {
}

