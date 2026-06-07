# Comprehensive Test Suite & Quality Assurance
## Event-Sourced Rewards System (Java 25)

### Overview
Complete test and quality assurance suite covering unit tests, integration tests, property-based tests, load tests, and mutation testing for the event-sourced rewards system.

---

## Test Categories

### 1. Unit Tests (7 tests) - `RewardEngineTest.java`
Tests core business logic in isolation using in-memory storage.

| Test | Purpose | Coverage |
|------|---------|----------|
| `earnCreatesBucket` | Verify that earning points creates a bucket | Domain layer, storage |
| `expirationRunsBeforeEarnAndEmitsEvent` | Verify expiration triggered before earn | Event-driven expiration |
| `redeemConsumesFifoAndAllowsPartialConsumption` | Verify FIFO consumption with partial buckets | Redemption logic |
| `redeemInsufficientThrows` | Verify IllegalArgumentException on insufficient points | Error handling |
| `getActiveBucketsExpiresFirst` | Verify `getActiveBuckets` triggers expiration | Expiration invariant |
| `inMemoryLoadExpiredBucketsWorks` | Verify storage SPI for expired bucket loading | Storage interface |
| RocksDB storage test (1 test) | Basic CRUD operations on RocksDB backend | Storage provider |

**Run:** `mvn test -Dtest=RewardEngineTest`

---

### 2. Integration Tests (5 tests) - `RewardEngineIntegrationTest.java`
Tests full business workflows with multiple operations.

| Test | Purpose | Coverage |
|------|---------|----------|
| `fullBusinessFlowWithExpirationAndRedemption` | Complete earn → expire → redeem scenario over 35 days | End-to-end workflow |
| `multipleCustomersAreIsolated` | Verify customer data isolation | Multi-customer support |
| `largeRedemptionAcrossMultipleBuckets` | Redeem 320 points across 5 buckets of 100 each | Complex FIFO logic |
| `insufficientPointsThrows` | Verify insufficient points error | Boundary conditions |
| `eventEmissionOrderMatchesBusinessLogic` | Verify [RewardExpired, RewardEarned] order | Event ordering |

**Run:** `mvn test -Dtest=RewardEngineIntegrationTest`

---

### 3. Property-Based Tests (4 tests, 4000+ random trials) - `EventExpirationPropertyTest.java`
Uses jqwik to generate randomized test cases and verify invariants.

| Test | Purpose | Data Generation |
|------|---------|-----------------|
| `expiredBucketsAreAlwaysRemoved` | Invariant: buckets > 40 days old are always removed | Points: 1-1000, DaysOld: 40-200 |
| `bucketsWithinWindowAreNeverExpired` | Invariant: buckets < 30 days old are never expired | Points: 1-1000, DaysOld: 1-28 |
| `expirationRespectsBoundary` | Invariant: at exactly 30 days, bucket is NOT expired | Points: 1-10000, Window: 30 days |
| `multipleExpiredBucketsAllRemoved` | Invariant: all expired buckets removed together | BucketCount: 1-5, Points: 100+ |

**Trials per test:** 1000 random inputs with edge cases mixed in
**Run:** `mvn test -Dtest=EventExpirationPropertyTest`

---

### 4. Bucket Redemption Property Tests (5 tests, 5000+ random trials) - `BucketRedemptionPropertyTest.java`
Tests FIFO redemption logic with randomly generated bucket configurations.

| Test | Purpose | Data Generation |
|------|---------|-----------------|
| `redemptionConsumesFifo` | Invariant: redemption always consumes FIFO | 1-10 buckets, 1-50 points/bucket |
| `exactRedemptionConsumesAllBuckets` | Invariant: exact redemption empties all buckets | 1-5 buckets, 10-100 points/bucket |
| `redemptionOrderPreservesBucketOrder` | Invariant: remaining buckets maintain earn order | 1-5 buckets, variable points |
| `insufficientPointsNeverConsumesPartially` | Invariant: failed redemption doesn't change state | 1-5 buckets, 1-100 points/bucket |

**Trials per test:** 1000 random inputs
**Run:** `mvn test -Dtest=BucketRedemptionPropertyTest`

---

### 5. Load & Performance Tests (5 tests) - `RewardEngineLoadTest.java`
Tests system performance under high volume scenarios.

| Test | Purpose | Load | SLA |
|------|---------|------|-----|
| `handleLargeNumberOfCustomers` | 100 customers × 100 events each = 10,000 events | 10K events | < 5 seconds |
| `handleLargeNumberOfBucketsPerCustomer` | 1,000 buckets for single customer | 1K buckets | < 2 seconds |
| `handleHighVolumeRedemptionSequence` | 100 earn + 50 redemptions | 50 redemptions | < 1 second |
| `expirationScalesWithBucketCount` | 500 expired buckets, trigger expiration | 500 buckets | < 500ms |

**Run:** `mvn test -Dtest=RewardEngineLoadTest`

---

### 6. Storage Provider Tests (2 tests) - `StorageProviderComparisonTest.java`
Verify both storage implementations conform to the SPI contract.

| Test | Purpose | Providers |
|------|---------|-----------|
| `inMemoryStorageBehavior` | Full SPI contract validation | InMemory |
| `rocksDbStorageBehavior` | Full SPI contract validation | RocksDB (skipped if unavailable) |

**SPI Contract Tests:**
- Put and load buckets
- FIFO ordering by earnedAt
- Delete specific bucket
- Load expired buckets by cutoff
- Non-existent customer returns empty list

**Run:** `mvn test -Dtest=StorageProviderComparisonTest`

---

### 7. Edge Case Tests (10 tests) - `EdgeCaseTest.java`
Boundary conditions and corner cases.

| Test | Purpose | Boundary |
|------|---------|----------|
| `zeroPointsEarn` | Zero points bucket handling | Min points = 0 |
| `singlePointRedemption` | Single point redemption | Min redemption = 1 |
| `redeemExactlyOnePoint` | Consume last point in bucket | Exact boundary |
| `nonExistentCustomerHasNoBuckets` | Empty result for unknown customer | Unknown customer |
| `redeemFromNonExistentCustomerThrows` | Insufficient points error | Edge case error |
| `veryLargePointsValue` | Long.MAX_VALUE / 2 handling | Max points ≈ 4.6B |
| `bucketsAtExactExpirationBoundary` | Exactly at 30-day boundary | Expiration boundary |
| `bucketsOneSecondPastBoundary` | Just past 30-day boundary | Expiration boundary + 1s |
| `multipleRedemptionsFromSingleBucket` | 3 redemptions from 300 points | Sequential operations |
| `earnAfterExpiration` | Earn new points after old expire | Temporal sequence |

**Run:** `mvn test -Dtest=EdgeCaseTest`

---

## Test Execution

### Run All Tests
```bash
mvn clean test
```

### Run Specific Test Class
```bash
mvn test -Dtest=RewardEngineTest
mvn test -Dtest=RewardEngineIntegrationTest
mvn test -Dtest=EventExpirationPropertyTest
mvn test -Dtest=BucketRedemptionPropertyTest
mvn test -Dtest=RewardEngineLoadTest
mvn test -Dtest=StorageProviderComparisonTest
mvn test -Dtest=EdgeCaseTest
```

### Run Specific Test Method
```bash
mvn test -Dtest=RewardEngineTest#fullBusinessFlowWithExpirationAndRedemption
```

### Skip Tests During Build
```bash
mvn clean compile -DskipTests
```

---

## Mutation Testing (PIT)

Verify test suite quality using PIT (Pitest).

### Run Mutation Tests
```bash
mvn clean test org.pitest:pitest-maven:mutationCoverage
```

### View Results
- HTML Report: `target/pit-reports/index.html`
- XML Report: `target/pit-reports/mutations.xml`

### Coverage Expectations
- **Instruction Coverage:** > 85%
- **Mutation Score:** > 80%
- **Highlighted Mutations:** Critical business rules (expiration, FIFO, points validation)

---

## Test Statistics

### Summary
| Category | Count | Approach |
|----------|-------|----------|
| Unit Tests | 7 | Deterministic, isolated |
| Integration Tests | 5 | Full workflow scenarios |
| Property-Based Tests | 9 | 9,000+ randomized trials |
| Load Tests | 5 | Performance benchmarks |
| Storage Provider Tests | 2 | SPI contract verification |
| Edge Case Tests | 10 | Boundary conditions |
| **Total** | **38** | **Deterministic + Randomized** |

### Coverage by Layer
- **Domain Layer:** All event types, records, sealed interface
- **Storage Layer:** SPI contract, in-memory, RocksDB
- **Engine Layer:** Earn, redeem, expiration, balance query
- **Expiration Layer:** Time-window logic, event emission
- **Ingestion Layer:** Event routing

---

## Key Invariants Verified

### Expiration Invariants
1. **Cutoff Check:** `earnedAt < now - window` → expired
2. **Boundary:** `earnedAt == now - window` → NOT expired (< check)
3. **Removal:** Expired buckets removed from storage after expiration
4. **Emission:** RewardExpired event emitted for each expired bucket

###Redemption Invariants
1. **FIFO:** Oldest buckets consumed first (by earnedAt)
2. **Partial:** Partial bucket consumption allowed
3. **Order:** Remaining buckets maintain earn order
4. **Idempotency:** Failed redemption doesn't change state

### Query Invariants
1. **Expiration First:** Expiration triggered before balance queries
2. **Consistency:** Multiple queries return same result
3. **Isolation:** Customer data never mixed

---

## Dependencies

### Test Framework
- **JUnit 5.10.2** - Core test framework
- **jqwik 1.8.2** - Property-based testing
- **AssertJ 3.24.1** - Fluent assertions

### Quality Tools
- **PIT 1.14.2** - Mutation testing
- **Maven Surefire 3.1.2** - Test execution and reporting

---

##Notes

- All tests are **deterministic** (use fixed Instants, no system time dependency)
- Tests are **isolated** (each test sets up its own storage instance)
- **RocksDB tests** gracefully skip if native library unavailable (Windows/Linux/Mac compatibility)
- **Load tests** validate performance on multi-customer, multi-bucket scenarios
- **Property-based tests** automatically generate edge cases (mixed in with random data)

---

Generated: 2026-06-08
Java Version: 25
Build Tool: Maven 3.9.4

---

## Interactive Console UI

A lightweight interactive console is included to manually exercise the rewards system. It is useful for demos and manual validation of flows.

Run the console (defaults to in-memory storage):

```powershell
mvn exec:java -Dexec.mainClass=com.example.rewards.console.ConsoleUI
```

System properties:
- `-Drewards.storage=rocksdb` to use RocksDB storage
- `-Drewards.rocks.path=./rocksdb-data` to set RocksDB path
- `-Drewards.expiration.days=30` to change expiration window

Supported commands (type `help` in the console):
- `earn <customerId> <points> [isoInstant]`
- `redeem <customerId> <points> [isoInstant]`
- `balance <customerId> [isoInstant]` (shows active buckets and total)
- `list <customerId> [isoInstant]` (lists buckets after running expiration)
- `help`, `exit`

Examples:

```
rewards> earn alice 100 2026-05-01T00:00:00Z
rewards> redeem alice 30
rewards> balance alice
rewards> list alice
rewards> exit
```

The console prints emitted events and resulting buckets for easy inspection.


