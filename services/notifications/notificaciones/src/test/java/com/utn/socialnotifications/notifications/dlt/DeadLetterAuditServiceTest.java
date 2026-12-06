package com.utn.socialnotifications.notifications.dlt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.core.JsonParseException;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.support.serializer.DeserializationException;

class DeadLetterAuditServiceTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);

    private DeadLetterAuditService auditService;

    @BeforeEach
    void setUp() {
        auditService = new DeadLetterAuditService(kafkaTemplate);
    }

    @Test
    void recordsDeadLetterEntryAndExtractsMetadata() {
        Exception ex = new IllegalArgumentException("Bad payload syntax");
        DeadLetterEventRecord record = auditService.record(
                "courses.events", 1, 100L, "key-1", "{\"bad\": true}", ex, true
        );

        assertNotNull(record.id());
        assertEquals("courses.events", record.topic());
        assertEquals(1, record.partition());
        assertEquals(100L, record.offset());
        assertEquals("key-1", record.recordKey());
        assertEquals("{\"bad\": true}", record.payload());
        assertEquals("IllegalArgumentException", record.exceptionType());
        assertEquals("Bad payload syntax", record.errorMessage());
        assertTrue(record.fatal());
        assertFalse(record.reprocessed());
    }

    @Test
    void filtersEventsByTopicFatalAndReprocessed() {
        auditService.record("topic.a", 0, 1L, "k1", "p1", new RuntimeException("DB down"), false);
        auditService.record("topic.a", 0, 2L, "k2", "p2", new IllegalArgumentException("poison"), true);
        auditService.record("topic.b", 0, 3L, "k3", "p3", new RuntimeException("Timeout"), false);

        List<DeadLetterEventRecord> topicAEvents = auditService.listEvents("topic.a", null, null);
        assertEquals(2, topicAEvents.size());

        List<DeadLetterEventRecord> fatalEvents = auditService.listEvents(null, true, null);
        assertEquals(1, fatalEvents.size());
        assertEquals("k2", fatalEvents.get(0).recordKey());

        List<DeadLetterEventRecord> pending = auditService.listEvents(null, null, false);
        assertEquals(3, pending.size());
    }

    @Test
    void classifiesPoisonPillsVersusTransientExceptions() {
        assertTrue(DeadLetterAuditService.isFatalException(new IllegalArgumentException("illegal")));
        assertTrue(DeadLetterAuditService.isFatalException(new JsonParseException(null, "malformed")));
        assertTrue(DeadLetterAuditService.isFatalException(new DeserializationException("fail", new byte[0], false, null)));
        assertTrue(DeadLetterAuditService.isFatalException(new RuntimeException("nested", new IllegalArgumentException("cause"))));

        assertFalse(DeadLetterAuditService.isFatalException(new IOException("Connection reset")));
        assertFalse(DeadLetterAuditService.isFatalException(new IllegalStateException("Transient lock timeout")));
    }

    @Test
    void anEventWithoutOrganizationIsClassifiedAsFatalDirectOrWrapped() {
        final MissingEventOrganizationException missing = new MissingEventOrganizationException();

        assertTrue(DeadLetterAuditService.isFatalException(missing));
        // What the listener container hands the dead-letter recoverer: the failure wrapped by the container.
        assertTrue(DeadLetterAuditService.isFatalException(
                new ListenerExecutionFailedException("Listener method threw", missing)));
        assertTrue(DeadLetterAuditService.isFatalException(
                new RuntimeException("outer", new IllegalStateException("middle", missing))));
    }

    @Test
    void anEventWithoutOrganizationIsRecordedAsFatal() {
        final Exception failure = new ListenerExecutionFailedException("Listener method threw",
                new MissingEventOrganizationException());

        auditService.record("courses.events", 0, 7L, "k", "{}", failure,
                DeadLetterAuditService.isFatalException(failure));

        final List<DeadLetterEventRecord> fatal = auditService.listEvents(null, true, null);
        assertEquals(1, fatal.size());
        assertEquals(7L, fatal.get(0).offset());
    }

    @Test
    void replaysDeadLetterEventSuccessfully() {
        DeadLetterEventRecord record = auditService.record(
                "challenges.events", 0, 10L, "chk-1", "{\"status\": \"DONE\"}", new RuntimeException("error"), false
        );

        DeadLetterReplayResponse response = auditService.replay(record.id());
        assertTrue(response.success());
        assertEquals("challenges.events", response.topic());

        verify(kafkaTemplate).send(eq("challenges.events"), eq("chk-1"), eq("{\"status\": \"DONE\"}"));

        DeadLetterEventRecord updated = auditService.getEvent(record.id()).orElseThrow();
        assertTrue(updated.reprocessed());
        assertNotNull(updated.reprocessedAt());

        // Replaying already reprocessed event
        DeadLetterReplayResponse idempotent = auditService.replay(record.id());
        assertTrue(idempotent.success());
        assertEquals("Already reprocessed", idempotent.message());
    }

    @Test
    void replayNonexistentReturnsNotFound() {
        DeadLetterReplayResponse response = auditService.replay(UUID.randomUUID());
        assertFalse(response.success());
        assertEquals("Record not found", response.message());
    }

    @Test
    void batchReplayAllDispatchesPendingRecords() {
        auditService.record("topic.x", 0, 1L, null, "msg-1", new RuntimeException("e1"), false);
        auditService.record("topic.x", 0, 2L, null, "msg-2", new RuntimeException("e2"), false);

        List<DeadLetterReplayResponse> results = auditService.replayAll("topic.x");
        assertEquals(2, results.size());
        assertTrue(results.get(0).success());
        assertTrue(results.get(1).success());

        DeadLetterSummaryResponse summary = auditService.getSummary();
        assertEquals(2, summary.totalEvents());
        assertEquals(2, summary.reprocessedCount());
        assertEquals(0, summary.fatalCount());
        assertEquals(2, summary.transientCount());
    }
}
