package com.example.rewards.config;

import com.example.rewards.engine.RewardEngine;
import com.example.rewards.expiration.EventDrivenExpirationService;
import com.example.rewards.ingestion.EventIngestionService;
import com.example.rewards.storage.InMemoryRewardStorage;
import com.example.rewards.storage.RewardStorage;
import com.example.rewards.storage.RocksDbRewardStorage;

import java.time.Duration;

/**
 * Configuration and dependency injection for the rewards system.
 *
 * This class wires together the complete system:
 * - Storage provider (pluggable: InMemory or RocksDB)
 * - Expiration service (time-window based)
 * - Reward engine (business logic)
 * - Ingestion service (event routing)
 *
 * Usage Pattern:
 * {@code
 * RewardConfiguration cfg = RewardConfiguration.defaultConfig("inmemory", Duration.ofDays(30), "");
 * EventIngestionService ingestion = cfg.getIngestionService();
 * ingestion.ingest(new RewardEarned("alice", 100, Instant.now()));
 * }
 *
 * Pluggable Storage:
 * The configuration supports switching storage providers at runtime:
 * - "inmemory": Use InMemoryRewardStorage (default, good for dev/test)
 * - "rocksdb": Use RocksDbRewardStorage (production, durable)
 *
 * This allows the same business logic to run against different storage backends
 * without code changes.
 *
 * @see InMemoryRewardStorage for development and testing
 * @see RocksDbRewardStorage for production durability
 */
public class RewardConfiguration {
    private final RewardStorage storage;
    private final EventDrivenExpirationService expirationService;
    private final RewardEngine engine;
    private final EventIngestionService ingestionService;

    /**
     * Initialize configuration with explicit dependencies.
     *
     * This constructor allows fine-grained control over storage and expiration settings.
     * Typically accessed via static factory methods (defaultConfig).
     *
     * Wiring Order (dependency flow):
     * 1. Storage (injected or created)
     * 2. ExpirationService (depends on Storage + Duration)
     * 3. Engine (depends on Storage + ExpirationService)
     * 4. IngestionService (depends on Engine)
     *
     * @param storage the persistent bucket store
     * @param expirationWindow the time window for bucket expiration (e.g., Duration.ofDays(30))
     * @param rocksDbPath (unused in constructor; provided for API compatibility)
     */
    public RewardConfiguration(RewardStorage storage, Duration expirationWindow, String rocksDbPath) {
        this.storage = storage;
        this.expirationService = new EventDrivenExpirationService(storage, expirationWindow);
        this.engine = new RewardEngine(storage, expirationService);
        this.ingestionService = new EventIngestionService(engine);
    }

    /**
     * Create a default configuration with in-memory storage and 30-day expiration.
     *
     * Convenience method for getting started quickly.
     *
     * @return RewardConfiguration with in-memory storage
     */
    public static RewardConfiguration defaultConfig() {
        return defaultConfig("inmemory", Duration.ofDays(30), "./rocksdb-data");
    }

    /**
     * Create a configuration with a specified storage provider.
     *
     * Storage Type Selection:
     * - "inmemory": Creates InMemoryRewardStorage (all data in heap memory)
     * - "rocksdb": Creates RocksDbRewardStorage at the specified path (durable)
     * - Any other value: defaults to in-memory storage
     *
     * @param storageType the storage provider type ("inmemory", "rocksdb", or other default to in-memory)
     * @param expirationWindow the bucket expiration window (typically Duration.ofDays(30))
     * @param rocksDbPath the file system path for RocksDB (required if storageType is "rocksdb")
     * @return RewardConfiguration with the specified storage
     * @throws RuntimeException if RocksDB fails to initialize at the given path
     */
    public static RewardConfiguration defaultConfig(String storageType, Duration expirationWindow, String rocksDbPath) {
        // Select storage provider based on type
        RewardStorage storage = switch (storageType.toLowerCase()) {
            case "rocksdb" -> new RocksDbRewardStorage(rocksDbPath);
            default -> new InMemoryRewardStorage();
        };
        return new RewardConfiguration(storage, expirationWindow, rocksDbPath);
    }

    // Accessors for components (used for integration, testing, and custom wiring)

    /**
     * Get the storage provider.
     *
     * @return the RewardStorage instance
     */
    public RewardStorage getStorage() { return storage; }

    /**
     * Get the expiration service.
     *
     * @return the EventDrivenExpirationService instance
     */
    public EventDrivenExpirationService getExpirationService() { return expirationService; }

    /**
     * Get the reward engine.
     *
     * @return the RewardEngine instance
     */
    public RewardEngine getEngine() { return engine; }

    /**
     * Get the ingestion service (primary entry point for events).
     *
     * @return the EventIngestionService instance
     */
    public EventIngestionService getIngestionService() { return ingestionService; }
}

