package com.utn.socialnotifications.chat.retention.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.OutboxStatus;
import com.utn.socialnotifications.notifications.outbox.OutboxClaimer;
import com.utn.socialnotifications.notifications.outbox.OutboxRelay;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Integration test verifying transactional Outbox publication and immutable audit
 * for administrative retention decisions (HU 5/2 - T07).
 */
@SpringBootTest
@Transactional
@DisplayName("HU 5/2 / T07 — Retention Decision Outbox Integration Test")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class RetentionDecisionOutboxIntegrationTest {

    @Autowired
    private RetentionDecisionAuditService retentionDecisionAuditService;

    @Autowired
    private ChannelRetentionRepository channelRetentionRepository;

    @Autowired
    private ChatChannelRepository chatChannelRepository;

    @Autowired
    private ChatChannelRetentionDecisionAuditRepository decisionAuditRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);

    private OutboxRelay outboxRelay;

    @BeforeEach
    void setUp() {
        // This test is about the decision surviving a broker outage, not about the lease: the claimer
        // hands the relay every pending row, so a retry is not held back by its backoff.
        final OutboxClaimer claimer = mock(OutboxClaimer.class);
        when(claimer.claimDue()).thenAnswer(
                invocation -> outboxEventRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING));
        outboxRelay = new OutboxRelay(claimer, outboxEventRepository, kafkaTemplate, 3, 3000L, 60_000L, 5000L,
                30_000L, 2000L);
    }

    @Test
    @DisplayName("Extension decision: persists audit and outbox atomically, and relay delivers to Kafka when available")
    void extensionDecisionPersistsAndRelays() throws Exception {
        final UUID courseId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final UUID adminId = UUID.randomUUID();
        final Instant now = Instant.now();
        final Instant newExpiresAt = now.plusSeconds(86400 * 365 * 2);
        final String newPeriod = "P2Y";
        final String reason = "Extensión concedida por revisión de cátedra";

        createChannel(channelId, courseId);
        createRetentionInPending(channelId, courseId);

        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        final ChatChannelRetentionDecisionAudit audit = retentionDecisionAuditService.recordExtensionDecision(
                channelId, adminId, reason, newPeriod, newExpiresAt
        );

        assertNotNull(audit.getDecisionId());
        assertEquals(RetentionDecisionAction.EXTENDED, audit.getAction());
        assertEquals(adminId, audit.getResponsibleUserId());

        final List<ChatChannelRetentionDecisionAudit> auditTrail =
                decisionAuditRepository.findByChannelIdOrderByDecidedAtDesc(channelId);
        assertEquals(1, auditTrail.size());
        assertEquals(audit.getDecisionId(), auditTrail.get(0).getDecisionId());

        final ChannelRetention updatedRetention = channelRetentionRepository.findById(channelId).orElseThrow();
        assertEquals(RetentionStatus.EXTENDIDO, updatedRetention.getRetentionStatus());
        assertEquals(newExpiresAt, updatedRetention.getRetentionExpiresAt());
        assertEquals(newPeriod, updatedRetention.getRetentionPeriod());
        assertEquals(adminId, updatedRetention.getDecisionBy());

        final List<OutboxEvent> pendingEvents = outboxEventRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        final Optional<OutboxEvent> matchingOutbox = pendingEvents.stream()
                .filter(e -> audit.getDecisionId().equals(e.getEventId()))
                .findFirst();

        assertTrue(matchingOutbox.isPresent(), "OutboxEvent must be persisted in PENDING status");
        final OutboxEvent outboxEvent = matchingOutbox.get();
        assertEquals(ChatRetentionEventProducer.EVENT_TYPE_EXTENDED, outboxEvent.getEventType());
        assertEquals(channelId, outboxEvent.getAggregateId());
        assertEquals(channelId.toString(), outboxEvent.getMessageKey());

        final JsonNode envelopeNode = objectMapper.readTree(outboxEvent.getPayload());
        final String eventIdStr = envelopeNode.has("event_id")
                ? envelopeNode.get("event_id").asText()
                : envelopeNode.get("eventId").asText();
        assertEquals(audit.getDecisionId().toString(), eventIdStr);

        final String eventTypeStr = envelopeNode.has("event_type")
                ? envelopeNode.get("event_type").asText()
                : envelopeNode.get("eventType").asText();
        assertEquals(ChatRetentionEventProducer.EVENT_TYPE_EXTENDED, eventTypeStr);

        final JsonNode payloadNode = envelopeNode.get("payload");
        assertEquals(audit.getDecisionId().toString(), payloadNode.get("decision_id").asText());
        assertEquals(channelId.toString(), payloadNode.get("channel_id").asText());
        assertEquals(courseId.toString(), payloadNode.get("course_id").asText());
        assertEquals("EXTENDIDO", payloadNode.get("retention_status").asText());
        assertEquals(newPeriod, payloadNode.get("new_retention_period").asText());
        assertFalse(payloadNode.has("text"), "Event payload must not contain message text");
        assertFalse(payloadNode.has("message_body"), "Event payload must not contain message body");

        outboxRelay.publishPending();

        final OutboxEvent publishedEvent = outboxEventRepository.findById(outboxEvent.getOutboxId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, publishedEvent.getStatus());
        assertNotNull(publishedEvent.getPublishedAt());

        verify(kafkaTemplate).send(eq("chat.events"), eq(channelId.toString()), eq(outboxEvent.getPayload()));
    }

    @Test
    @DisplayName("Kafka failure does not lose decision or audit record; relay retries until published")
    void kafkaFailureDoesNotLoseDecision() {
        final UUID courseId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final UUID adminId = UUID.randomUUID();
        final Instant now = Instant.now();

        createChannel(channelId, courseId);
        createRetentionInPending(channelId, courseId);

        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("Kafka broker down")))
                .thenReturn(CompletableFuture.completedFuture(null));

        final ChatChannelRetentionDecisionAudit audit = retentionDecisionAuditService.recordAnonymizationDecision(
                channelId, adminId, "Cumplimiento del período legal"
        );

        final Optional<ChatChannelRetentionDecisionAudit> auditInDb =
                decisionAuditRepository.findByDecisionId(audit.getDecisionId());
        assertTrue(auditInDb.isPresent(), "Audit record must be intact even if Kafka is down");

        final ChannelRetention retentionInDb = channelRetentionRepository.findById(channelId).orElseThrow();
        assertEquals(RetentionStatus.ANONIMIZADO, retentionInDb.getRetentionStatus(),
                "Decision must remain applied in DB");

        outboxRelay.publishPending();

        final List<OutboxEvent> pendingAfterFailure =
                outboxEventRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        final Optional<OutboxEvent> stillPending = pendingAfterFailure.stream()
                .filter(e -> audit.getDecisionId().equals(e.getEventId()))
                .findFirst();
        assertTrue(stillPending.isPresent(), "Event must remain in PENDING status for retry");
        assertEquals(1, stillPending.get().getAttempts());

        outboxRelay.publishPending();

        final OutboxEvent recoveredEvent = outboxEventRepository.findById(stillPending.get().getOutboxId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, recoveredEvent.getStatus(),
                "Event must be marked PUBLISHED after broker recovers");
    }

    private void createChannel(final UUID channelId, final UUID courseId) {
        final DirectPlan plan = new DirectPlan(
                RoomKind.STUDENT_TEACHER,
                courseId,
                RoomAccess.HIDDEN,
                ArchiveEffect.RETAIN_UNDER_REGIME,
                false,
                false,
                true
        );
        final ChatChannel channel = ChatChannel.fromPlan(
                channelId,
                "Test Channel",
                plan,
                "pair-" + channelId,
                Instant.now()
        , Organizations.ORG_A);
        chatChannelRepository.save(channel);
    }

    private void createRetentionInPending(final UUID channelId, final UUID courseId) {
        final ChannelRetention retention = new ChannelRetention(
                channelId,
                courseId,
                ChannelRetentionType.STUDENT_TEACHER,
                Instant.now().minusSeconds(86400 * 30),
                Instant.now().minusSeconds(3600),
                "P5Y",
                com.utn.socialnotifications.chat.model.RetentionClass.ACADEMIC
        );
        retention.markPendingDecision();
        channelRetentionRepository.save(retention);
    }
}
