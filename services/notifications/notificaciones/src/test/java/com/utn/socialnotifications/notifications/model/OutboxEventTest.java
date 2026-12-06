package com.utn.socialnotifications.notifications.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OutboxEventTest {

    @Test
    void lifecycle_methods_update_status_attempts_and_key() {
        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-10-01T10:00:00Z");
        OutboxEvent event = new OutboxEvent(eventId, "TYPE", "AGG", aggregateId, "topic", "{}", createdAt);

        assertNotNull(event.getOutboxId());
        assertEquals(eventId, event.getEventId());
        assertEquals("TYPE", event.getEventType());
        assertEquals("AGG", event.getAggregateType());
        assertEquals(aggregateId, event.getAggregateId());
        assertEquals("topic", event.getDestinationTopic());
        assertEquals("{}", event.getPayload());
        assertEquals(OutboxStatus.PENDING, event.getStatus());
        assertEquals(0, event.getAttempts());
        assertEquals(createdAt, event.getCreatedAt());
        assertNull(event.getPublishedAt());

        event.assignMessageKey("key-1");
        event.incrementAttempts();
        event.markPublished(createdAt.plusSeconds(1));

        assertEquals("key-1", event.getMessageKey());
        assertEquals(1, event.getAttempts());
        assertEquals(OutboxStatus.PUBLISHED, event.getStatus());
        assertEquals(createdAt.plusSeconds(1), event.getPublishedAt());
        assertTrue(event.toString().contains("TYPE"));
    }

    @Test
    void a_new_row_is_due_from_its_creation_and_a_lease_moves_it_forward() {
        Instant createdAt = Instant.parse("2026-10-01T10:00:00Z");
        OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "TYPE", "AGG", UUID.randomUUID(),
                "topic", "{}", createdAt);

        assertEquals(createdAt, event.getNextAttemptAt());
        assertNull(event.getLastError());

        event.renewLease(createdAt.plusSeconds(30));

        assertEquals(createdAt.plusSeconds(30), event.getNextAttemptAt());
    }

    @Test
    void a_failure_that_may_retry_keeps_the_row_pending_and_schedules_the_next_attempt() {
        Instant createdAt = Instant.parse("2026-10-01T10:00:00Z");
        OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "TYPE", "AGG", UUID.randomUUID(),
                "topic", "{}", createdAt);

        event.recordFailure("broker down", createdAt.plusSeconds(9), false);

        assertEquals(OutboxStatus.PENDING, event.getStatus());
        assertEquals(1, event.getAttempts());
        assertEquals("broker down", event.getLastError());
        assertEquals(createdAt.plusSeconds(9), event.getNextAttemptAt());
    }

    @Test
    void an_exhausted_failure_marks_the_row_failed_and_leaves_its_schedule_alone() {
        Instant createdAt = Instant.parse("2026-10-01T10:00:00Z");
        OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "TYPE", "AGG", UUID.randomUUID(),
                "topic", "{}", createdAt);

        event.recordFailure("too big", createdAt.plusSeconds(9), true);

        assertEquals(OutboxStatus.FAILED, event.getStatus());
        assertEquals(createdAt, event.getNextAttemptAt());
    }

    @Test
    void the_stored_failure_reason_is_never_blank_and_never_longer_than_its_column() {
        OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "TYPE", "AGG", UUID.randomUUID(),
                "topic", "{}", Instant.parse("2026-10-01T10:00:00Z"));

        event.recordFailure(" ", Instant.now(), false);
        assertEquals("Unknown publish failure", event.getLastError());

        event.recordFailure(null, Instant.now(), false);
        assertEquals("Unknown publish failure", event.getLastError());

        event.recordFailure("x".repeat(900), Instant.now(), false);
        assertEquals(500, event.getLastError().length());
    }

    @Test
    void mark_failed_and_identity_equality_work() {
        OutboxEvent first = new OutboxEvent(UUID.randomUUID(), "TYPE", "AGG", UUID.randomUUID(),
                "topic", "{}", Instant.parse("2026-10-01T10:00:00Z"));
        OutboxEvent second = new OutboxEvent(UUID.randomUUID(), "TYPE", "AGG", UUID.randomUUID(),
                "topic", "{}", Instant.parse("2026-10-01T10:00:00Z"));

        first.markFailed();

        assertEquals(OutboxStatus.FAILED, first.getStatus());
        assertEquals(first, first);
        assertNotEquals(first, second);
        assertNotEquals(first, "event");
    }
}
