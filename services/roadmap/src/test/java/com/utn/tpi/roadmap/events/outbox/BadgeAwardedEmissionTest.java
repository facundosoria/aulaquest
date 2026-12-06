package com.utn.tpi.roadmap.events.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.services.BadgeEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Encolado de {@code BADGE_AWARDED} en el outbox (HU-21, T-21.2).
 * Sin topic configurado (como en los tests), la fila queda {@code PENDING}.
 */
@SpringBootTest
class BadgeAwardedEmissionTest {

    @Autowired
    private BadgeEventService badgeEvents;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID course;

    private UUID student;

    @BeforeEach
    void setUp() {
        course = UUID.randomUUID();
        student = UUID.randomUUID();
    }

    @Test
    void awardedBadgeIsEnqueuedAsPendingWithoutTopic() {
        UUID badge = UUID.randomUUID();

        award(badge);

        List<OutboxEventEntity> events = eventsForStudent();
        assertEquals(1, events.size());
        OutboxEventEntity event = events.get(0);
        assertEquals(OutboxService.BADGE_AWARDED, event.getEventType());
        assertEquals(OutboxService.AGGREGATE_BADGE, event.getAggregateType());
        assertEquals(badge, event.getAggregateId());
        assertEquals(course, event.getCourseCohortId());
        assertEquals(student.toString(), event.getMessageKey());
        assertEquals(OutboxStatus.PENDING, event.getStatus());
        assertEquals(0, event.getAttempts());
        assertNull(event.getDestinationTopic());
    }

    @Test
    void envelopeCarriesTheOrganizationAndTheBadgeContent() throws Exception {
        UUID badge = UUID.randomUUID();

        award(badge);

        OutboxEventEntity event = eventsForStudent().get(0);
        JsonNode root = objectMapper.readTree(event.getPayload());
        assertEquals(7, root.size(), "canonical six fields plus organization_id");
        assertEquals(event.getEventId().toString(), root.get("event_id").asText());
        assertEquals(OutboxService.BADGE_AWARDED, root.get("event_type").asText());
        assertEquals(1, root.get("event_version").asInt());
        assertTrue(root.get("timestamp").isTextual(), "timestamp ISO 8601 como string (contrato del bus)");
        assertEquals("tema-10-roadmap-service", root.get("producer").asText());
        assertEquals(event.getOrganizationId().toString(), root.get("organization_id").asText());

        JsonNode payload = root.get("payload");
        assertEquals(4, payload.size());
        assertEquals(course.toString(), payload.get("course_cohort_id").asText());
        assertEquals(course.toString(), payload.get("course_id").asText());
        assertEquals(student.toString(), payload.get("student_id").asText());
        assertEquals(badge.toString(), payload.get("badge_id").asText());
    }

    @Test
    void eachAwardIsItsOwnEvent() {
        award(UUID.randomUUID());
        award(UUID.randomUUID());

        List<OutboxEventEntity> events = eventsForStudent();
        assertEquals(2, events.size());
        assertTrue(events.stream().allMatch(e -> OutboxService.BADGE_AWARDED.equals(e.getEventType())));
        assertEquals(2, events.stream().map(OutboxEventEntity::getEventId).distinct().count());
    }

    @Test
    void rollbackOfTheAwardDiscardsTheEvent() {
        UUID badge = UUID.randomUUID();

        transactions.executeWithoutResult(status -> {
            badgeEvents.badgeAwarded(course, student, badge);
            status.setRollbackOnly();
        });

        assertTrue(eventsForStudent().isEmpty());
    }

    @Test
    void outsideATransactionItFails() {
        UUID badge = UUID.randomUUID();

        assertThrows(IllegalTransactionStateException.class,
                () -> badgeEvents.badgeAwarded(course, student, badge));
        assertTrue(eventsForStudent().isEmpty());
    }

    private void award(UUID badge) {
        transactions.executeWithoutResult(status -> badgeEvents.badgeAwarded(course, student, badge));
    }

    private List<OutboxEventEntity> eventsForStudent() {
        return outboxEventRepository.findAll().stream()
                .filter(e -> student.toString().equals(e.getMessageKey()) && course.equals(e.getCourseCohortId()))
                .toList();
    }
}
