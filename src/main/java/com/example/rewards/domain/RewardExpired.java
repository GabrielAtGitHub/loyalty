package com.example.rewards.domain;

import java.time.Instant;

/**
 * Immutable event representing expired reward points.
 *
 * When points reach the end of their expiration window, this event is automatically emitted
 * by {@link com.example.rewards.expiration.EventDrivenExpirationService} before any business
 * operation (earn, redeem, or balance query) on that customer.
 *
 * This is a system-generated event (not a user action). It represents the point in time when
 * previously-earned points became expired and were removed from the active ledger.
 *
 * Invariants:
 * - customerId must not be null or empty
 * - points must be the number of points that expired
 * - earnedAt is the original instant when the points were earned
 * - expiredAt is the instant when the expiration check occurred (typically Instant.now())
 * - The time difference (expiredAt.minus(earnedAt)) is always >= expirationWindow
 * - ExpiredAt is deterministic for a given earnedAt and expirationWindow
 *
 * Expiration Semantics (deterministic, time-window based):
 * An earn event at time T expires when the current time becomes T + expirationWindow (30 days by default).
 * More precisely: earnedAt < (now - expirationWindow) implies expiration.
 * Note the strict < check: at exactly (now - expirationWindow), the bucket is NOT yet expired.
 *
 * Event-sourcing note: RewardExpired events are automatically emitted and recorded. They allow
 * complete auditability: reading all events in timeline order reveals when points expired.
 *
 * @param customerId the customer whose points expired
 * @param points the number of points that expired
 * @param earnedAt the original instant when the points were earned
 * @param expiredAt the instant the expiration check was performed (often current time)
 */
public record RewardExpired(String customerId, long points, Instant earnedAt, Instant expiredAt) implements RewardEvent {
}

