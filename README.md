# **Event‑Sourced Rewards System (Java 25)**  
A deterministic, auditable rewards engine built on:

- **Event‑sourced domain model**  
- **Bucket‑based FIFO ledger**  
- **Event‑driven expiration**  
- **Pluggable storage providers** (RocksDB + In‑Memory)

This system is designed for correctness, replayability, and high‑integrity financial behavior.

---

## **📦 Data Model**

The system uses a small, principled set of immutable domain structures.  
Each structure exists because it supports a specific invariant in the ledger.

### **1. RewardEvent (sealed interface)**  
All state transitions originate from events.  
This ensures the ledger is fully reconstructable.

Subtypes:

- **RewardEarned** — adds a new bucket  
- **RewardRedeemed** — consumes buckets FIFO  
- **RewardExpired** — emitted automatically when buckets age out  

### **2. RewardBucket (record)**  
```
RewardBucket(long points, Instant earnedAt)
```

Why this design?

- Buckets represent *atomic earning units*
  - The transformation from UDS to points was simplified by directly using points. A business layer using the API could handle the conversion from UDS to points, allowing the rewards engine to focus solely on points management.
- FIFO redemption becomes trivial
  - Without guaranteeing redemption and expiration ordering, the logic would be complex and error‑prone. With buckets, we can simply consume from the oldest bucket until the redemption amount is satisfied. 
- Expiration is a pure timestamp comparison  
- No mutable balance fields → no drift, no race conditions  

### **3. RewardStorage (SPI)**  
A pluggable persistence abstraction:

- `putBucket(customerId, bucket)`  
- `loadBuckets(customerId)`  
- `deleteBucket(customerId, earnedAt)`  
- `loadExpiredBuckets(customerId, cutoff)`  

Two implementations:

- **InMemoryRewardStorage** — deterministic, ideal for tests  
- **RocksDbRewardStorage** — production‑grade, lexicographically sortable keys  

### **4. EventDrivenExpirationService**  
Runs expiration *on demand*:

- before earn  
- before redeem  
- before balance query  

This ensures deterministic behavior without background threads.

### **5. RewardEngine**  
The heart of the system:

- Applies expiration  
- Applies earn/redeem logic  
- Emits events  
- Guarantees FIFO redemption  

---

## Documentation Links
- [ARCHITECTURE.md](./ARCHITECTURE.md) - Detailed system architecture and design

---

## **⚖️ A Real Trade‑Off: Event‑Sourcing CQRS versus State-based or State-first alternatives**

The initial decision was to chose **event-sourced architecture** because models naturally reflect the reality of a rewards ledger, and life in general. **State-based models** optimize for storage and CPU while requiring more complex logic to enforce invariants and lose key benefits. They are still more traditional from human perspective, but less aligned with the domain.

| Invariant                                                                    | **Event‑Sourcing + CQRS** | **State‑Based / State‑First**  |
|------------------------------------------------------------------------------|---------------------------|--------------------------------|
| **[FIFO redemption](ca://s?q=Explain_FIFO_redemption_in_rewards_system)**    | ⭐⭐⭐⭐⭐                     | ⭐⭐ (must be manually enforced) |
| **[Deterministic expiration](ca://s?q=Explain_deterministic_expiration)**    | ⭐⭐⭐⭐⭐                     | ⭐⭐ (requires recomputation)    |
| **[Auditability](ca://s?q=Explain_event_sourcing_auditability)**             | ⭐⭐⭐⭐⭐                     | ⭐⭐ (audit log is separate)     |
| **[Replayability](ca://s?q=Explain_event_sourcing_replay)**                  | ⭐⭐⭐⭐⭐                     | ⭐ (no replay)                  |
| **[Temporal debugging](ca://s?q=Explain_temporal_debugging_event_sourcing)** | ⭐⭐⭐⭐⭐                     | ⭐⭐                             |
| **[Distributed consistency](ca://s?q=Explain_event_sourcing_consistency)**   | ⭐⭐⭐⭐                      | ⭐⭐                             |
| **[Operational simplicity](ca://s?q=Explain_state_based_simplicity)**        | ⭐⭐                        | ⭐⭐⭐⭐⭐                          |

## 🧭 Alternatives to event sourcing

### 1. **State‑based CRUD**
The simplest alternative: store only the latest state. Optimized for current balance, no history; storage and CPU.

**Use when:**
- You don’t need history
- You don’t need replay
- You want minimal operational overhead

**Tradeoffs:**
- No audit trail
- No temporal debugging
- Hard to reason about causality

---

### 2. **Change Data Capture (CDC)**
Capture changes from the DB transaction log (Debezium, Maxwell, etc.) and publish them as events.

**Use when:**
- You want events but don’t want to rewrite your domain model
- You want to retrofit event streams onto an existing system
- You want auditability without event‑sourced aggregates

**Tradeoffs:**
- Events are inferred, not intentional
- Harder to enforce domain invariants
- No command‑side replay

---

### 3. **Audit‑log + State Model**
Store the current state normally, but also store an immutable audit log of changes.

**Use when:**
- You need compliance
- You need traceability
- You don’t need full replay semantics

**Tradeoffs:**
- Audit log is not the source of truth
- Replay cannot rebuild state deterministically
- Still requires careful schema design

---

### 4. **CQRS without Event Sourcing**
Separate read/write models, but writes update state directly (no event store).

**Use when:**
- You want scalability and read‑model optimization
- You don’t need event replay
- You want simpler operational semantics

**Tradeoffs:**
- No temporal reconstruction
- No event‑driven domain model
- Read models must be rebuilt from snapshots or DB dumps

---

### 5. **Temporal Databases**
Databases that natively store time‑travel state (bitemporal tables, system‑versioned tables).

**Use when:**
- You need full history
- You need “as‑of” queries
- You want SQL‑native time travel

**Tradeoffs:**
- No domain events
- No replay semantics
- Harder to integrate with event‑driven systems

---

### 6. **Log‑centric architectures (Kafka as system of record)**
Use Kafka (or Pulsar/Redpanda) as the primary log of changes, but not event‑sourced aggregates.

**Use when:**
- You want immutable logs
- You want replay
- You want distributed consistency

**Tradeoffs:**
- No aggregate‑level invariants
- No domain‑driven event modeling
- Requires careful schema evolution

---

## 🧩 How they compare to event sourcing

| Approach              | Replayable | Auditable | Enforces Domain Invariants | Operational Complexity |
|-----------------------|------------|-----------|----------------------------|------------------------|
| **Event Sourcing**    | ⭐⭐⭐⭐⭐      | ⭐⭐⭐⭐⭐     | ⭐⭐⭐⭐⭐                      | High                   |
| **CDC**               | ⭐⭐⭐        | ⭐⭐⭐⭐      | ⭐⭐                         | Medium                 |
| **Audit Log + State** | ⭐⭐         | ⭐⭐⭐⭐      | ⭐⭐                         | Low                    |
| **CQRS (no ES)**      | ⭐          | ⭐⭐        | ⭐⭐⭐                        | Medium                 |
| **Temporal DB**       | ⭐⭐⭐        | ⭐⭐⭐⭐      | ⭐                          | Low                    |
| **Kafka as SoR**      | ⭐⭐⭐⭐       | ⭐⭐⭐       | ⭐⭐                         | Medium‑High            |
| **CRUD**              | ⭐          | ⭐         | ⭐                          | Very Low               |

---
## **⚖️ Related Real Trade‑Off: Event‑Driven CQRS with Computed Query**

For the rewards balance query, we also chose to compute the balance on demand rather than maintaining a running total. This is a similar trade‑off to the expiration strategy. 
The estimated number of events is in tens for a year with the upper limit in hundreds.
Pros:
- CPU cost of processing events is negligible, 
- Simplicity
  - Formal correctness prof 
  - Auditability 

Cons:
- Cost of computing the balance on demand.

Data driven future optimizations:
- Add a caching layer 
- Pre‑compute balances asynchronously without changing the core event‑sourced model.

---

## **⚖️ Another Real Trade‑Off: Event‑Driven versus Background Expiration**

A major architectural decision was choosing **event‑driven expiration** instead of a background sweeper.

### **Option A — Background Sweeper (rejected)**  
Pros:
- Expiration happens continuously  
- Buckets always “clean”  

Cons:
- Requires scheduling infrastructure  
- Harder to test deterministically  
- Race conditions between sweeper and redemption  
- Harder to reason about correctness  

### **Option B — Event‑Driven Expiration (chosen)**  
Pros:
- Deterministic  
- Easy to test  
- No concurrency hazards  
- Expiration always happens *before* any balance‑dependent operation  

Cons:
- Expiration only runs when the customer interacts  
- Requires careful ordering in the engine  

**Why we chose it:**  
Determinism and auditability matter more than background freshness.  
This system is designed for correctness first.

---

# **Running the ConsoleUI**

The project includes an interactive **ConsoleUI** located at:

```
com.example.rewards.console.ConsoleUI
```

This provides a REPL (Read‑Eval‑Print Loop) for manually testing the **event‑sourced rewards system**.  
You can earn points, redeem points, inspect buckets, and simulate expiration using timestamps.

---

## **1. Prerequisites**

Make sure you have:

- **Java 25** (or the version configured in your `pom.xml`)
- **Maven 3.9+**

Verify:

```bash
java -version
mvn -version
```

---

## **2. Build the project**

From the project root:

```bash
mvn clean package
```

---

## **3. Run the ConsoleUI**

Launch the interactive console:

```bash
mvn exec:java
```

You should see:

```
Rewards Console UI - type 'help' for commands. Using storage: inmemory
rewards>
```

---

## **4. Configuring storage & expiration (optional)**

The ConsoleUI reads configuration from **system properties**.

### **Storage provider**
- In‑memory (default):
  ```bash
  -Drewards.storage=inmemory
  ```
- RocksDB:
  ```bash
  -Drewards.storage=rocksdb
  ```

### **Expiration window**
Set expiration window in days:

```bash
-Drewards.expiration.days=30
```

### **RocksDB data path**
```bash
-Drewards.rocks.path=./rocksdb-data
```

### **Full example (RocksDB + 60‑day expiration)**

```bash
mvn exec:java -Drewards.storage=rocksdb -Drewards.expiration.days=60 -Drewards.rocks.path=/tmp/rewardsdb
mvn exec:java -Dexec.mainClass=com.example.rewards.console.ConsoleUI -Drewards.storage=rocksdb -Drewards.expiration.days=60 -Drewards.rocks.path=/tmp/rewardsdb
```

---

## **5. Console commands**

The ConsoleUI supports the following commands:

| Command                                     | Description                          |
|---------------------------------------------|--------------------------------------|
| `earn <customerId> <points> [isoInstant]`   | Create an earn event                 |
| `redeem <customerId> <points> [isoInstant]` | Redeem points FIFO                   |
| `balance <customerId> [isoInstant]`         | Show total points + active buckets   |
| `list <customerId> [isoInstant]`            | List active buckets after expiration |
| `help`                                      | Show command summary                 |
| `exit` / `quit`                             | Exit the console                     |

---

## **6. Using timestamps**

All commands accept an **optional ISO‑8601 timestamp**, e.g.:

```
2026-06-01T00:00:00Z
```

If omitted, the system uses:

```
Instant.now()
```

This allows you to simulate expiration by backdating earn events.

---

## **7. Example session**

```
rewards> earn alice 100 2026-05-01T00:00:00Z
emitted: RewardEarned[customerId=alice, points=100, timestamp=2026-05-01T00:00:00Z]

rewards> balance alice
Total points for alice: 100
  bucket: RewardBucket[points=100, earnedAt=2026-05-01T00:00:00Z]

rewards> redeem alice 30
emitted: RewardRedeemed[customerId=alice, points=30, timestamp=2026-06-01T00:00:00Z]

rewards> list alice
RewardBucket[points=70, earnedAt=2026-05-01T00:00:00Z]

rewards> exit
Bye
```

---

## **8. Notes**

- With **in‑memory storage**, data lasts only for the session.
- With **RocksDB**, data persists across runs.
- Expiration is **event‑driven**, meaning it runs automatically before:
    - earn
    - redeem
    - balance
    - list

---

## **🚀 What I Would Add With More Time**

### **1. Full REST API Layer**
A clean HTTP interface for earn/redeem/balance operations.

### **2. Kafka‑Based Event Ingestion**
Allow the system to ingest events from a distributed stream.

### **3. Snapshotting for Large Ledgers**
Event‑sourced systems benefit from periodic snapshots to reduce replay cost.

### **4. RocksDB Column Families**
Separate buckets, metadata, and expiration indexes for better compaction behavior.

### **5. Observability**
Metrics for:
- expiration latency
- bucket count per customer
- RocksDB read/write amplification
- OpenTelemetry integration for tracing

### **6. Formal Invariant Tests**
Property‑based tests ensuring:
- FIFO redemption
- ledger conservation
- expiration monotonicity

---

## **🤖 AI Tools Used**

I used **Microsoft Copilot** to:

- Generate boilerplate class structures
- Produce consistent domain models
- Draft storage provider scaffolding
- Create documentation and architectural explanations
- Accelerate iteration on expiration logic and engine wiring

All logic, invariants, and architectural decisions were reviewed and refined manually/intelectually.

AI accelerated research and implementation of actual choices (e.g., RocksDB key design) and helped maintain consistency across layers.
A lot of the documentation was also generated with AI assistance, ensuring clarity and completeness. I found it useful as a learning tool myself.

---