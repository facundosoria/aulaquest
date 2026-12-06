package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit test for {@link OutboxEventEntity} (US-138 T07, transactional-outbox
 * spec: "An outbox row carries the documented fields"). Plain construction
 * test, no persistence context, mirroring {@code OrderEntityTest}.
 */
class OutboxEventEntityTest {

    private static final UUID ID = UUID.randomUUID();
    private static final String AGGREGATE_TYPE = "ORDER";
    private static final Long AGGREGATE_ID = 42L;
    private static final String TOPIC = "accounting.holds.commands";
    private static final String EVENT_TYPE = "HOLD_CREATE_REQUESTED";
    private static final String PAYLOAD = "{\"orderId\":42}";

    @Test
    @DisplayName("builder: carries every documented field and defaults processed to false")
    void builder_shouldCarryDocumentedFields_andDefaultProcessedFalse() {
        Instant createdAt = Instant.now();

        OutboxEventEntity entity = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ID)
                .aggregateType(AGGREGATE_TYPE)
                .aggregateId(AGGREGATE_ID)
                .topic(TOPIC)
                .eventType(EVENT_TYPE)
                .payload(PAYLOAD)
                .createdAt(createdAt)
                .build();

        assertNotNull(entity);
        assertEquals(ID, entity.getId());
        assertEquals(AGGREGATE_TYPE, entity.getAggregateType());
        assertEquals(AGGREGATE_ID, entity.getAggregateId());
        assertEquals(TOPIC, entity.getTopic());
        assertEquals(EVENT_TYPE, entity.getEventType());
        assertEquals(PAYLOAD, entity.getPayload());
        assertEquals(createdAt, entity.getCreatedAt());
        assertFalse(entity.isProcessed(), "processed must default to false");
    }

    @Test
    @DisplayName("builder: explicit processed=true is preserved")
    void builder_shouldPreserveExplicitProcessedTrue() {
        OutboxEventEntity entity = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ID)
                .aggregateType(AGGREGATE_TYPE)
                .aggregateId(AGGREGATE_ID)
                .topic(TOPIC)
                .eventType(EVENT_TYPE)
                .payload(PAYLOAD)
                .createdAt(Instant.now())
                .processed(true)
                .build();

        assertEquals(true, entity.isProcessed());
    }

    @Test
    @DisplayName("builder: a new row has no failed attempts, no retry time and is not failed (US-5219 T06)")
    void builder_shouldDefaultRetryStateToNoAttempts() {
        OutboxEventEntity entity = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ID)
                .aggregateType(AGGREGATE_TYPE)
                .aggregateId(AGGREGATE_ID)
                .topic(TOPIC)
                .eventType(EVENT_TYPE)
                .payload(PAYLOAD)
                .createdAt(Instant.now())
                .build();

        assertEquals(0, entity.getAttempts());
        assertNull(entity.getNextAttemptAt());
        assertFalse(entity.isFailed(), "failed must default to false");
    }

    @Test
    @DisplayName("builder: explicit attempts, nextAttemptAt and failed are preserved (US-5219 T06)")
    void builder_shouldPreserveExplicitRetryState() {
        Instant retryAt = Instant.parse("2026-10-01T12:00:02Z");

        OutboxEventEntity entity = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ID)
                .aggregateType(AGGREGATE_TYPE)
                .aggregateId(AGGREGATE_ID)
                .topic(TOPIC)
                .eventType(EVENT_TYPE)
                .payload(PAYLOAD)
                .createdAt(Instant.now())
                .attempts(3)
                .nextAttemptAt(retryAt)
                .failed(true)
                .build();

        assertEquals(3, entity.getAttempts());
        assertEquals(retryAt, entity.getNextAttemptAt());
        assertTrue(entity.isFailed());
        assertFalse(entity.isProcessed(), "failing a row does not mark it processed");
    }

    @Test
    @DisplayName("setters: the retry state can be updated in place (US-5219 T06)")
    void setters_shouldUpdateRetryState() {
        OutboxEventEntity entity = new OutboxEventEntity();

        entity.setAttempts(1);
        entity.setNextAttemptAt(Instant.EPOCH);
        entity.setFailed(true);

        assertEquals(1, entity.getAttempts());
        assertEquals(Instant.EPOCH, entity.getNextAttemptAt());
        assertTrue(entity.isFailed());
    }

    @Test
    @DisplayName("goal aggregate types: documented values that fit the aggregate_type column (US-9472 T03)")
    void goalAggregateTypes_shouldFitAggregateTypeColumn() {
        assertEquals("GOAL_CONTRIBUTION", OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertEquals("GOAL", OutboxEventEntity.AGGREGATE_GOAL);
        assertTrue(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.length() <= OutboxEventEntity.AGGREGATE_TYPE_LENGTH,
                "GOAL_CONTRIBUTION must fit the aggregate_type column");
        assertTrue(OutboxEventEntity.AGGREGATE_GOAL.length() <= OutboxEventEntity.AGGREGATE_TYPE_LENGTH,
                "GOAL must fit the aggregate_type column");
    }
}
