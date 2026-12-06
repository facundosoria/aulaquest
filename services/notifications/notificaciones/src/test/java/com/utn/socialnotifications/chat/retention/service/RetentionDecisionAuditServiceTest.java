package com.utn.socialnotifications.chat.retention.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.InvalidRetentionStateTransitionException;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.OutboxStatus;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit test suite for {@link RetentionDecisionAuditService} (HU 5/2 - T07).
 */
@DisplayName("HU 5/2 / T07 — Retention Decision Audit Service Unit Suite")
class RetentionDecisionAuditServiceTest {

    private ChannelRetentionRepository channelRetentionRepository;
    private ChatChannelRetentionDecisionAuditRepository decisionAuditRepository;
    private OutboxEventRepository outboxEventRepository;
    private ObjectMapper objectMapper;
    private RetentionDecisionAuditService service;

    @BeforeEach
    void setUp() {
        channelRetentionRepository = mock(ChannelRetentionRepository.class);
        decisionAuditRepository = mock(ChatChannelRetentionDecisionAuditRepository.class);
        outboxEventRepository = mock(OutboxEventRepository.class);
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

        service = new RetentionDecisionAuditServiceImpl(
                channelRetentionRepository,
                decisionAuditRepository,
                outboxEventRepository,
                objectMapper,
                "chat.events"
        );
    }

    @Test
    @DisplayName("recordExtensionDecision: transitions channel, saves audit, and enqueues outbox event (BR-01, BR-02)")
    void recordExtensionDecisionSuccess() {
        final UUID channelId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();
        final UUID adminId = UUID.randomUUID();
        final Instant archivedAt = Instant.now().minusSeconds(86400 * 30);
        final Instant oldExpiresAt = Instant.now().minusSeconds(3600);
        final Instant newExpiresAt = Instant.now().plusSeconds(86400 * 365);
        final String newPeriod = "P1Y";
        final String reason = "Extensión académica por investigación en curso";

        final ChannelRetention retention = new ChannelRetention(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                archivedAt, oldExpiresAt, "P5Y", RetentionClass.ACADEMIC
        );
        retention.markPendingDecision();

        when(channelRetentionRepository.findById(channelId)).thenReturn(Optional.of(retention));
        when(decisionAuditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        final ChatChannelRetentionDecisionAudit audit = service.recordExtensionDecision(
                channelId, adminId, reason, newPeriod, newExpiresAt
        );

        assertNotNull(audit);
        assertNotNull(audit.getDecisionId());
        assertEquals(channelId, audit.getChannelId());
        assertEquals(courseId, audit.getCourseId());
        assertEquals(RetentionDecisionAction.EXTENDED, audit.getAction());
        assertEquals(adminId, audit.getResponsibleUserId());
        assertEquals(RetentionStatus.PENDIENTE_DE_DECISION, audit.getRetentionStatusBefore());
        assertEquals(RetentionStatus.EXTENDIDO, audit.getRetentionStatusAfter());
        assertEquals(newExpiresAt, audit.getNewRetentionExpiresAt());
        assertEquals(newPeriod, audit.getNewRetentionPeriod());
        assertEquals(reason, audit.getReason());
        assertEquals("chat_channel:" + channelId, audit.getAffectedResource());

        assertEquals(RetentionStatus.EXTENDIDO, retention.getRetentionStatus());
        assertEquals(newExpiresAt, retention.getRetentionExpiresAt());
        assertEquals(newPeriod, retention.getRetentionPeriod());
        assertNotNull(retention.getDecisionAt());
        assertEquals(adminId, retention.getDecisionBy());
        verify(channelRetentionRepository).save(retention);

        final ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository, times(1)).save(outboxCaptor.capture());

        final OutboxEvent savedOutbox = outboxCaptor.getValue();
        assertEquals(audit.getDecisionId(), savedOutbox.getEventId());
        assertEquals(ChatRetentionEventProducer.EVENT_TYPE_EXTENDED, savedOutbox.getEventType());
        assertEquals(channelId, savedOutbox.getAggregateId());
        assertEquals("chat.events", savedOutbox.getDestinationTopic());
        assertEquals(channelId.toString(), savedOutbox.getMessageKey());
        assertEquals(OutboxStatus.PENDING, savedOutbox.getStatus());

        final String payloadJson = savedOutbox.getPayload();
        assertTrue(payloadJson.contains(audit.getDecisionId().toString()));
        assertTrue(payloadJson.contains(channelId.toString()));
        assertTrue(payloadJson.contains(courseId.toString()));
        assertTrue(payloadJson.contains("EXTENDIDO"));
        assertTrue(payloadJson.contains(newPeriod));
        assertFalse(payloadJson.contains("message_body"));
        assertFalse(payloadJson.contains("text"));
    }

    @Test
    @DisplayName("recordAnonymizationDecision: transitions channel, saves audit, and enqueues outbox event (BR-01, BR-02)")
    void recordAnonymizationDecisionSuccess() {
        final UUID channelId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();
        final UUID adminId = UUID.randomUUID();
        final Instant archivedAt = Instant.now().minusSeconds(86400 * 30);
        final Instant expiresAt = Instant.now().minusSeconds(3600);
        final String reason = "Período concluido sin requerimientos legales pendientes";

        final ChannelRetention retention = new ChannelRetention(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                archivedAt, expiresAt, "P5Y", RetentionClass.ACADEMIC
        );
        retention.markPendingDecision();

        when(channelRetentionRepository.findById(channelId)).thenReturn(Optional.of(retention));
        when(decisionAuditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        final ChatChannelRetentionDecisionAudit audit = service.recordAnonymizationDecision(
                channelId, adminId, reason
        );

        assertNotNull(audit);
        assertNotNull(audit.getDecisionId());
        assertEquals(channelId, audit.getChannelId());
        assertEquals(courseId, audit.getCourseId());
        assertEquals(RetentionDecisionAction.ANONYMIZATION_REQUESTED, audit.getAction());
        assertEquals(adminId, audit.getResponsibleUserId());
        assertEquals(RetentionStatus.PENDIENTE_DE_DECISION, audit.getRetentionStatusBefore());
        assertEquals(RetentionStatus.ANONIMIZADO, audit.getRetentionStatusAfter());
        assertNull(audit.getNewRetentionExpiresAt());
        assertNull(audit.getNewRetentionPeriod());
        assertEquals(reason, audit.getReason());

        assertEquals(RetentionStatus.ANONIMIZADO, retention.getRetentionStatus());
        assertNotNull(retention.getDecisionAt());
        assertEquals(adminId, retention.getDecisionBy());
        verify(channelRetentionRepository).save(retention);

        final ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository, times(1)).save(outboxCaptor.capture());

        final OutboxEvent savedOutbox = outboxCaptor.getValue();
        assertEquals(audit.getDecisionId(), savedOutbox.getEventId());
        assertEquals(ChatRetentionEventProducer.EVENT_TYPE_ANONYMIZATION_REQUESTED, savedOutbox.getEventType());
        assertEquals(channelId, savedOutbox.getAggregateId());
        assertEquals(OutboxStatus.PENDING, savedOutbox.getStatus());

        final String payloadJson = savedOutbox.getPayload();
        assertTrue(payloadJson.contains(audit.getDecisionId().toString()));
        assertTrue(payloadJson.contains("ANONIMIZADO"));
        assertFalse(payloadJson.contains("message_body"));
        assertFalse(payloadJson.contains("content"));
    }

    @Test
    @DisplayName("recordExtensionDecision: throws ConversationNotFoundException when channel not found")
    void recordExtensionDecisionNotFound() {
        final UUID channelId = UUID.randomUUID();
        when(channelRetentionRepository.findById(channelId)).thenReturn(Optional.empty());

        assertThrows(ConversationNotFoundException.class, () ->
                service.recordExtensionDecision(channelId, UUID.randomUUID(), "test", "P1Y", Instant.now())
        );

        verifyNoInteractions(decisionAuditRepository);
        verifyNoInteractions(outboxEventRepository);
    }

    @Test
    @DisplayName("recordAnonymizationDecision: throws ConversationNotFoundException when channel not found")
    void recordAnonymizationDecisionNotFound() {
        final UUID channelId = UUID.randomUUID();
        when(channelRetentionRepository.findById(channelId)).thenReturn(Optional.empty());

        assertThrows(ConversationNotFoundException.class, () ->
                service.recordAnonymizationDecision(channelId, UUID.randomUUID(), "test")
        );

        verifyNoInteractions(decisionAuditRepository);
        verifyNoInteractions(outboxEventRepository);
    }

    @Test
    @DisplayName("recordExtensionDecision: throws InvalidRetentionStateTransitionException when already anonymized")
    void recordExtensionDecisionAlreadyAnonymized() {
        final UUID channelId = UUID.randomUUID();
        final ChannelRetention retention = new ChannelRetention(
                channelId, UUID.randomUUID(), ChannelRetentionType.STUDENT_TEACHER,
                Instant.now(), Instant.now().plusSeconds(3600), "P5Y", RetentionClass.ACADEMIC
        );
        retention.markPendingDecision();
        retention.markAnonymized();

        when(channelRetentionRepository.findById(channelId)).thenReturn(Optional.of(retention));

        assertThrows(InvalidRetentionStateTransitionException.class, () ->
                service.recordExtensionDecision(channelId, UUID.randomUUID(), "test", "P1Y", Instant.now())
        );
    }

    @Test
    @DisplayName("getDecisionAuditTrail and getDecisionAudit: return expected audit entries")
    void getDecisionAuditQueries() {
        final UUID channelId = UUID.randomUUID();
        final UUID decisionId = UUID.randomUUID();
        final ChatChannelRetentionDecisionAudit audit = mock(ChatChannelRetentionDecisionAudit.class);

        when(decisionAuditRepository.findByChannelIdOrderByDecidedAtDesc(channelId))
                .thenReturn(List.of(audit));
        when(decisionAuditRepository.findByDecisionId(decisionId))
                .thenReturn(Optional.of(audit));

        final List<ChatChannelRetentionDecisionAudit> trail = service.getDecisionAuditTrail(channelId);
        assertEquals(1, trail.size());

        final Optional<ChatChannelRetentionDecisionAudit> found = service.getDecisionAudit(decisionId);
        assertTrue(found.isPresent());
        assertEquals(audit, found.get());
    }
}
