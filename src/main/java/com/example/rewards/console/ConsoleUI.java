package com.example.rewards.console;

import com.example.rewards.config.RewardConfiguration;
import com.example.rewards.domain.*;
import com.example.rewards.ingestion.EventIngestionService;
import com.example.rewards.engine.RewardEngine;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.Duration;
import java.util.List;
import java.util.Scanner;

/**
 * Interactive console UI for the event-sourced rewards system.
 *
 * Provides a REPL (Read-Eval-Print-Loop) for manual exploration and testing of the rewards system.
 * Users can earn points, redeem them, and query balances interactively.
 *
 * Supported Commands:
 * - earn <customerId> <points> [isoInstant]     Create an earn event
 * - redeem <customerId> <points> [isoInstant]  Create a redeem event
 * - balance <customerId> [isoInstant]          Query active buckets and total points
 * - list <customerId> [isoInstant]              List active buckets (after expiration)
 * - help                                         Show command summary
 * - exit / quit                                  Exit the console
 *
 * Time Parameter:
 * Commands accept an optional ISO 8601 instant timestamp (e.g., 2026-06-01T00:00:00Z).
 * If omitted, the current time (Instant.now()) is used. This allows testing expiration
 * scenarios by backdating earn events.
 *
 * Persistence:
 * The console uses the configured storage provider (in-memory or RocksDB).
 * Data persists for the lifetime of the console process.
 * With RocksDB, data persists across console sessions.
 *
 * Configuration:
 * Storage provider and expiration window can be configured via system properties:
 * - -Drewards.storage=inmemory|rocksdb (default: inmemory)
 * - -Drewards.expiration.days=N (default: 30)
 * - -Drewards.rocks.path=<path> (default: ./rocksdb-data)
 *
 * Example Usage:
 * rewards> earn alice 100 2026-05-01T00:00:00Z
 * rewards> balance alice
 * rewards> redeem alice 30
 * rewards> exit
 *
 * @see EventIngestionService for event processing
 * @see RewardEngine for business logic
 * @see RewardConfiguration for dependency injection
 */
public class ConsoleUI {
    /**
     * Entry point and main REPL loop.
     *
     * Initialization:
     * 1. Load configuration from system properties
     * 2. Create reward system (storage + engine + ingestion)
     * 3. Start interactive loop (read commands from stdin)
     *
     * REPL Loop:
     * - Prompt user for input ("rewards> ")
     * - Parse command and arguments
     * - Dispatch to appropriate handler (earn, redeem, balance, list)
     * - Print results or error messages
     * - Continue until user enters "exit" or EOF
     *
     * @param args unused; configuration via system properties
     */
    public static void main(String[] args) {
        // Load configuration from system properties
        // These can be set via -D flags when running the application
        String storage = System.getProperty("rewards.storage", "inmemory");
        Duration window = Duration.ofDays(Long.parseLong(System.getProperty("rewards.expiration.days", "30")));
        String rocksPath = System.getProperty("rewards.rocks.path", "./rocksdb-data");

        // Initialize the reward system with configured storage
        RewardConfiguration cfg = RewardConfiguration.defaultConfig(storage, window, rocksPath);
        EventIngestionService ingestion = cfg.getIngestionService();
        RewardEngine engine = cfg.getEngine();

        // Start interactive loop
        Scanner scanner = new Scanner(System.in);
        System.out.println("Rewards Console UI - type 'help' for commands. Using storage: " + storage);

        while (true) {
            System.out.print("rewards> ");
            if (!scanner.hasNextLine()) break;
            String line = scanner.nextLine().trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split("\\s+");
            String cmd = parts[0].toLowerCase();
            try {
                switch (cmd) {
                    case "help" -> printHelp();
                    case "exit", "quit" -> {
                        System.out.println("Bye");
                        return;
                    }
                    case "earn" -> handleEarn(parts, ingestion);
                    case "redeem" -> handleRedeem(parts, ingestion);
                    case "balance" -> handleBalance(parts, engine);
                    case "list" -> handleList(parts, engine);
                    default -> System.out.println("Unknown command: " + cmd + " (type 'help')");
                }
            } catch (Exception e) {
                System.out.println("Error: " + e.getMessage());
            }
        }
    }

    private static void printHelp() {
        System.out.println("Commands:");
        System.out.println("  earn <customerId> <points> [isoInstant]  - create an earn event");
        System.out.println("  redeem <customerId> <points> [isoInstant] - create a redeem event");
        System.out.println("  balance <customerId> [isoInstant] - show active buckets and total balance");
        System.out.println("  list <customerId> [isoInstant] - list active buckets (after expiration)");
        System.out.println("  help - show this help");
        System.out.println("  exit - quit");
    }

    private static void handleEarn(String[] parts, EventIngestionService ingestion) {
        if (parts.length < 3) {
            System.out.println("Usage: earn <customerId> <points> [isoInstant]");
            return;
        }
        String customer = parts[1];
        long points = Long.parseLong(parts[2]);
        Instant at = parseOptionalInstant(parts, 3, Instant::now);
        RewardEarned e = new RewardEarned(customer, points, at);
        List<RewardEvent> emitted = ingestion.ingest(e);
        emitted.forEach(ev -> System.out.println("emitted: " + ev));
    }

    private static void handleRedeem(String[] parts, EventIngestionService ingestion) {
        if (parts.length < 3) {
            System.out.println("Usage: redeem <customerId> <points> [isoInstant]");
            return;
        }
        String customer = parts[1];
        long points = Long.parseLong(parts[2]);
        Instant at = parseOptionalInstant(parts, 3, Instant::now);
        RewardRedeemed r = new RewardRedeemed(customer, points, at);
        List<RewardEvent> emitted = ingestion.ingest(r);
        emitted.forEach(ev -> System.out.println("emitted: " + ev));
    }

    private static void handleBalance(String[] parts, RewardEngine engine) {
        if (parts.length < 2) {
            System.out.println("Usage: balance <customerId> [isoInstant]");
            return;
        }
        String customer = parts[1];
        Instant at = parseOptionalInstant(parts, 2, Instant::now);
        List<RewardBucket> buckets = engine.getActiveBuckets(customer, at);
        long total = buckets.stream().mapToLong(RewardBucket::points).sum();
        System.out.println("Total points for " + customer + ": " + total);
        buckets.forEach(b -> System.out.println("  bucket: " + b));
    }

    private static void handleList(String[] parts, RewardEngine engine) {
        if (parts.length < 2) {
            System.out.println("Usage: list <customerId> [isoInstant]");
            return;
        }
        String customer = parts[1];
        Instant at = parseOptionalInstant(parts, 2, Instant::now);
        List<RewardBucket> buckets = engine.getActiveBuckets(customer, at);
        if (buckets.isEmpty()) System.out.println("(no active buckets)");
        buckets.forEach(b -> System.out.println(b));
    }

    private static Instant parseOptionalInstant(String[] parts, int idx, java.util.function.Supplier<Instant> defaultSupplier) {
        if (parts.length > idx) {
            try {
                return Instant.parse(parts[idx]);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("Invalid ISO instant: " + parts[idx]);
            }
        }
        return defaultSupplier.get();
    }
}

