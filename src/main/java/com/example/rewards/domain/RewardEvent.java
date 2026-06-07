package com.example.rewards.domain;

/**
 * Sealed interface representing immutable reward domain events.
 *
 * This is the root of an event-sourced model where all state changes are represented as immutable
 * events. The system maintains complete auditability by recording every event that occurred.
 *
 * Permitted implementations:
 * - {@link RewardEarned} - customer earns points at a specific instant
 * - {@link RewardRedeemed} - customer redeems points at a specific instant
 * - {@link RewardExpired} - points expire due to time-window constraints
 *
 * All events are immutable records (Java 25) with deterministic equality based on their fields.
 * This allows events to be stored, replayed, and reasoned about without side effects.
 *
 * @see RewardEarned
 * @see RewardRedeemed
 * @see RewardExpired
 */
public sealed interface RewardEvent permits RewardEarned, RewardRedeemed, RewardExpired {
}

