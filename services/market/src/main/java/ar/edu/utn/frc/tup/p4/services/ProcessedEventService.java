package ar.edu.utn.frc.tup.p4.services;

import java.util.UUID;

/**
 * Idempotent-consumption dedupe check (US-138 T07, design KD7;
 * saga-messaging spec: "Idempotent consumption by eventId"), scoped by
 * organization and consumer (identity adoption, B3). Every listener calls this
 * at the start of its {@code REQUIRED} transaction, before any seam call, so
 * the dedupe record commits atomically with the transition it guards.
 */
public interface ProcessedEventService {

    /**
     * Consumer name of everything read from {@code accounting.events}.
     */
    String CONSUMER_ACCOUNTING_EVENTS = "accounting-events";

    /**
     * Consumer name of everything read from {@code courses.events}.
     */
    String CONSUMER_COURSES_EVENTS = "courses-events";

    /**
     * Records {@code eventId} as processed for the organization and consumer,
     * inside the caller's active transaction. A concurrent duplicate hits the
     * dedupe table's primary key at flush time and propagates, rolling back
     * the whole transaction; the redelivery then short-circuits on
     * {@code existsById}. The same {@code eventId} under another organization
     * or consumer is a different record.
     *
     * @param organizationId organization the event is processed under
     * @param consumer consumer name, one of the {@code CONSUMER_*} constants
     * @param eventId identifier of the command/event being processed
     * @param eventType domain command/event type, recorded for observability
     * @return {@code true} when this is the first time the event is recorded
     *     for that organization and consumer; {@code false} when it was
     *     already recorded
     * @throws IllegalStateException when no database transaction is
     *         currently active
     */
    boolean markProcessed(UUID organizationId, String consumer, UUID eventId, String eventType);
}
