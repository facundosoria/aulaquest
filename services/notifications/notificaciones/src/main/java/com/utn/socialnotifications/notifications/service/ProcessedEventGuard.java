package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Atomically claims event identifiers for idempotent Kafka consumption.
 *
 * <p>Each claim executes an {@code INSERT … ON CONFLICT DO NOTHING} in the caller's
 * transaction. Running in the same transaction as the notification persistence means
 * that if composition or saving fails the claim also rolls back, so a Kafka redeliver
 * will find no durable row and will process the event again — no notification is lost.
 * The {@code ON CONFLICT DO NOTHING} clause is atomic at the database level, so a
 * concurrent duplicate delivery either inserts its own row (impossible — PK clash) or
 * gets 0 rows affected and returns {@code false}, without raising any exception.</p>
 */
@Component
public class ProcessedEventGuard {

    /** Repository that performs the atomic claim insert. */
    private final ProcessedEventRepository repository;

    ProcessedEventGuard(final ProcessedEventRepository processedEvents) {
        this.repository = processedEvents;
    }

    /**
     * Attempts to claim {@code eventId} for {@code consumerGroup}.
     *
     * <p>Runs in the caller's transaction. Returns {@code true} when the row was
     * inserted (this delivery is the first) and {@code false} when the event was
     * already claimed (duplicate delivery — the caller must skip all side-effects).</p>
     *
     * @param eventId event to claim.
     * @param consumerGroup consumer group claiming the event.
     * @return {@code true} if this call claimed the event; {@code false} if already claimed.
     */
    public boolean claim(final UUID eventId, final String consumerGroup) {
        return repository.insertIfAbsent(eventId, Instant.now(), consumerGroup) > 0;
    }
}
