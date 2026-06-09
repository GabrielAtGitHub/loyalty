# Architecture documentation — Event‑sourced rewards system

## 1. Overview

This system is a **Java event‑sourced rewards engine** with:

- **Event‑sourced domain model** — all state changes are represented as immutable events.
- **Bucket‑based FIFO ledger** — each earn becomes a bucket; redemption consumes buckets in time order.
- **Event‑driven expiration** — expiration is executed on demand before any balance‑dependent operation.
- **Pluggable storage providers** — `RewardStorage` SPI with RocksDB and in‑memory implementations.

The design prioritizes **auditability**, **determinism**, and **testability** over background automation.

---

## 2. Core components

### 2.1 Domain layer (`com.example.rewards.domain`)

- **`RewardEvent` (sealed interface)**  
  Root of the event hierarchy; all state transitions are expressed as events.

- **`RewardEarned`**  
  Represents earning points; each instance becomes a `RewardBucket`.

- **`RewardRedeemed`**  
  Represents redemption requests; drives FIFO bucket consumption.

- **`RewardExpired`**  
  Represents expiration of previously earned points; emitted by the expiration service.

- **`RewardBucket`**  
  Immutable record:  
  ```java
  RewardBucket(long points, Instant earnedAt);
  ```  
  This is the atomic unit of the ledger—every earn is a bucket, and redemption/expiration operate over buckets.

### 2.2 Storage layer (`com.example.rewards.storage`)

- **`RewardStorage` (SPI)**  
  Abstracts persistence:

  ```java
  void putBucket(String customerId, RewardBucket bucket);
  List<RewardBucket> loadBuckets(String customerId);
  void deleteBucket(String customerId, Instant earnedAt);
  List<RewardBucket> loadExpiredBuckets(String customerId, Instant cutoff);
  ```

- **`InMemoryRewardStorage`**  
  - Backed by `ConcurrentHashMap<String, NavigableMap<Long, RewardBucket>>`.
  - Uses `TreeMap` keyed by `earnedAt.toEpochMilli()` for deterministic FIFO ordering.
  - Ideal for tests and local runs.

- **`RocksDbRewardStorage`**  
  - Uses RocksDB with keys of the form:  
    `customerId|epochMillis`  
  - This ensures lexicographic ordering by customer and time.
  - Provides:
    - Prefix scan for all buckets of a customer.
    - Range scan for expired buckets (by timestamp).

### 2.3 Expiration layer (`com.example.rewards.expiration`)

- **`EventDrivenExpirationService`**

  Responsibilities:

  - Holds `RewardStorage` and `Duration expirationWindow`.
  - Implements:
    ```java
    List<RewardExpired> expireForCustomer(String customerId, Instant now);
    ```
  - Logic:
    1. Compute cutoff: `cutoff = now.minus(expirationWindow)`.
    2. Load expired buckets via `loadExpiredBuckets(customerId, cutoff)`.
    3. Delete each expired bucket.
    4. Emit corresponding `RewardExpired` events.

  Expiration is **not** scheduled; it is invoked explicitly by the engine before any operation that depends on current balance.

### 2.4 Engine layer (`com.example.rewards.engine`)

- **`RewardEngine`**

  Dependencies:

  - `RewardStorage`
  - `EventDrivenExpirationService`

  Key methods:

  - `List<RewardEvent> earn(RewardEarned event)`
  - `List<RewardEvent> redeem(RewardRedeemed event)`
  - `List<RewardBucket> getActiveBuckets(String customerId, Instant now)`

  Invariants:

  - **Expiration always runs first**:
    - `expireForCustomer(customerId, now)` is called before:
      - inserting new buckets (earn)
      - consuming buckets (redeem)
      - reading active buckets (balance).
  - **Redemption is FIFO**:
    - Buckets are loaded in chronological order.
    - Redemption walks buckets from oldest to newest, consuming points until the requested amount is satisfied or buckets are exhausted.
  - **Partial bucket consumption**:
    - If a bucket has more points than needed, it is rewritten with the remaining points.
    - If fully consumed, it is deleted.

### 2.5 Ingestion layer (`com.example.rewards.ingestion`)

- **`EventIngestionService`**

  Responsibilities:

  - Accepts `RewardEvent` instances.
  - Routes them to the appropriate engine method using pattern matching / switch:
    - `RewardEarned` → `engine.earn(...)`
    - `RewardRedeemed` → `engine.redeem(...)`
    - `RewardExpired` → passthrough (already produced by expiration).

  This layer is the natural integration point for REST, Kafka, or other external interfaces.

### 2.6 Configuration & entry point (`com.example.rewards.config`, `App`)

- **`RewardConfiguration`**

  Wires:

  - Chooses `RewardStorage` implementation (RocksDB or in‑memory).
  - Constructs `EventDrivenExpirationService`.
  - Constructs `RewardEngine`.
  - Constructs `EventIngestionService`.

- **`App` / `ConsoleUI`**

  - Provides a simple interactive console to:
    - earn points
    - redeem points
    - view active buckets
    - implicitly trigger expiration.

---

## 3. Data model and storage design

### 3.1 Buckets instead of balances

Rather than storing a mutable “current balance”, the system stores **buckets**:

- Each earn → one `RewardBucket`.
- Redemption and expiration operate over buckets.
- Balance is derived as:
  \[
  \text{balance} = \sum_{\text{active buckets}} \text{points}
  \]

This design:

- Makes FIFO redemption trivial.
- Makes expiration a pure timestamp comparison.
- Preserves full audit trail (you can see exactly which bucket was earned when and how it was consumed).

### 3.2 Key design for RocksDB

Keys are:

```text
customerId|epochMillis
```

Properties:

- All buckets for a customer are contiguous in keyspace.
- Within a customer, buckets are ordered by `earnedAt`.
- Prefix scans (`customerId|`) yield all buckets for that customer in FIFO order.
- Range scans over timestamps allow efficient expiration queries.

---

## 4. Main flows

### 4.1 Earn flow

1. Receive `RewardEarned(customerId, points, timestamp)`.
2. Engine calls `expireForCustomer(customerId, timestamp)`.
3. Engine writes a new `RewardBucket(points, timestamp)` via `RewardStorage.putBucket`.
4. Engine returns:
   - all `RewardExpired` events produced by expiration
   - the `RewardEarned` event itself.

### 4.2 Redeem flow

1. Receive `RewardRedeemed(customerId, points, timestamp)`.
2. Engine calls `expireForCustomer(customerId, timestamp)`.
3. Engine loads buckets via `loadBuckets(customerId)` (FIFO).
4. Walk buckets:
   - consume points from oldest bucket first.
   - delete or rewrite buckets accordingly.
5. Engine returns:
   - all `RewardExpired` events produced by expiration
   - the `RewardRedeemed` event.

### 4.3 Balance query

1. Call `getActiveBuckets(customerId, now)`.
2. Engine calls `expireForCustomer(customerId, now)`.
3. Engine returns `loadBuckets(customerId)`—only non‑expired buckets.

---

## 5. Key trade‑off: event‑driven vs background expiration

**Background expiration (rejected)**:

- Would require a scheduler or job system.
- Introduces concurrency between sweeper and user operations.
- Harder to test deterministically.
- More complex operationally.

**Event‑driven expiration (chosen)**:

- Runs only when needed (on earn/redeem/balance).
- Deterministic and easy to test.
- No concurrent mutation from background jobs.
- Simpler deployment.

The trade‑off is **freshness vs determinism**.  
This architecture chooses determinism and auditability, accepting that expiration is triggered by user activity rather than continuous background processing.

---

## 6. Possible future extensions

With more time, natural extensions include:

- **REST API layer** over `EventIngestionService`.
- **Kafka ingestion** for external event streams.
- **Snapshotting** for very large ledgers (to avoid replay cost).
- **Additional event types** (e.g., `RewardAdjusted`, `RewardTransferred`).
- **Column families in RocksDB** for buckets vs metadata.
- **Observability**: metrics for expiration, bucket counts, RocksDB performance.
- **Formal property‑based tests** for invariants (FIFO, conservation, monotonic expiration).

