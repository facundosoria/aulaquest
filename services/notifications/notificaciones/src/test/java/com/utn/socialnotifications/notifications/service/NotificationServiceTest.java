package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerGate;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerResolver;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerRoutingDecision;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerSkipLogger;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerSkipReason;
import com.utn.socialnotifications.shared.dto.ChallengeCompletedPayload;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.kafka.support.Acknowledgment;

class NotificationServiceTest {

    private static final Set<String> CHALLENGES_ALLOWED = Set.of("CHALLENGE_COMPLETED");
    private static final Set<String> CHALLENGES_ALLOWED_WITH_RANKING =
            Set.of("CHALLENGE_COMPLETED", "RANKING_PERCENTILE_REACHED");
    private static final Set<String> SYSTEM_NOTIFICATIONS_ALLOWED = Set.of(
            "ACADEMIC_DATA_EXPIRING", "STUDENT_AT_HIGH_RISK", "EXPORT_READY");

    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final ProcessedEventGuard processedEventGuard = mock(ProcessedEventGuard.class);
    private final InAppChannel inAppChannel = mock(InAppChannel.class);
    private final ObjectMapper objectMapper = mock(ObjectMapper.class);
    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final TriggerResolver triggerResolver = mock(TriggerResolver.class);
    private final TriggerSkipLogger triggerSkipLogger = mock(TriggerSkipLogger.class);
    private final UUID adminA = UUID.randomUUID();
    private final NotificationTemplateEngine templateEngine = mock(NotificationTemplateEngine.class);
    private final NotificationService service =
            new NotificationService(notificationRepository, processedEventGuard, inAppChannel, objectMapper,
                    meterRegistry, new TriggerGate(triggerResolver, triggerSkipLogger),
                    new NotificationComposer(
                            new NotificationRecipientResolver(Organizations.acceptingDirectory()),
                            templateEngine, objectMapper));

    private final UUID eventId = UUID.randomUUID();
    private final UUID recipientId = UUID.randomUUID();
    private final EventEnvelope<Map<String, Object>> envelope =
            new EventEnvelope<>(eventId, "CHALLENGE_COMPLETED", 1, Instant.now(), "source",
                    Organizations.ORG_A,
                    Map.of("id_user", recipientId.toString()));

    @BeforeEach
    void setUp() throws Exception {
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(envelope);
        when(triggerResolver.resolve(anyString()))
                .thenReturn(new TriggerRoutingDecision.Active("TRIGGER", "TPL", TriggerChannel.IN_APP));
        when(templateEngine.render(anyString(), nullable(Map.class)))
                .thenReturn(RenderedNotification.notFound("event"));
        when(processedEventGuard.claim(any(UUID.class), anyString())).thenReturn(true);
    }

    @Test
    void persistsNotificationSendsInAppAndAcks() throws Exception {
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-a", acknowledgment, CHALLENGES_ALLOWED);

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        Notification saved = notificationCaptor.getValue();
        assertEquals(eventId, saved.getEventId());
        assertEquals("CHALLENGE_COMPLETED", saved.getEventType());
        verify(inAppChannel).send(saved);
        verify(processedEventGuard).claim(eventId, "social-notifications-group");
        verify(triggerResolver).resolve("CHALLENGE_COMPLETED");
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acceptsAllowedSystemNotificationEventType() throws Exception {
        EventEnvelope<Map<String, Object>> expiring =
                new EventEnvelope<>(eventId, "ACADEMIC_DATA_EXPIRING", 1, Instant.now(), "source",
                        Organizations.ORG_A,
                        Map.of("student_id", recipientId.toString()));
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(expiring);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-system", acknowledgment, SYSTEM_NOTIFICATIONS_ALLOWED);

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        assertEquals("ACADEMIC_DATA_EXPIRING", notificationCaptor.getValue().getEventType());
        verify(inAppChannel).send(notificationCaptor.getValue());
        verify(processedEventGuard).claim(eq(eventId), anyString());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void skipsWhenEventWasAlreadyProcessed() {
        when(processedEventGuard.claim(eq(eventId), anyString())).thenReturn(false);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-b", acknowledgment, CHALLENGES_ALLOWED);

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
    }

    @Test
    void rejectsUnsupportedVersionAndAcks() throws Exception {
        EventEnvelope<String> v2Envelope =
                new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_COMPLETED", 2, Instant.now(), "source", Organizations.ORG_A, "payload");
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(v2Envelope);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-v2", acknowledgment, CHALLENGES_ALLOWED);

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        assertEquals(1, discarded("unsupported_version"));
    }

    @Test
    void rejectsNullVersionAndAcks() throws Exception {
        EventEnvelope<String> nullVersionEnvelope =
                new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_COMPLETED", null, Instant.now(), "source", Organizations.ORG_A, "payload");
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(nullVersionEnvelope);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-no-version", acknowledgment, CHALLENGES_ALLOWED);

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        assertEquals(1, discarded("unsupported_version"));
    }

    @Test
    void rejectsEventTypeOutsideAllowlistAndAcks() throws Exception {
        EventEnvelope<String> stale =
                new EventEnvelope<>(UUID.randomUUID(), "DATA_STALE_DETECTED", 1, Instant.now(), "source", Organizations.ORG_A, "payload");
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(stale);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-stale", acknowledgment, SYSTEM_NOTIFICATIONS_ALLOWED);

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        assertEquals(1, discarded("unsupported_type"));
    }

    @Test
    void logsKnownNonNotifyingChallengeEventAtDebugWithoutUnsupportedMetric() throws Exception {
        EventEnvelope<String> corrected =
                new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_CORRECTED", 1, Instant.now(),
                        "practical-challenge-service", Organizations.ORG_A, "payload");
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(corrected);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        Logger logback = (Logger) LoggerFactory.getLogger(NotificationService.class);
        Level previousLevel = logback.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logback.setLevel(Level.DEBUG);
        logback.addAppender(appender);

        try {
            service.processEvent("json-corrected", acknowledgment, CHALLENGES_ALLOWED);
        } finally {
            logback.detachAppender(appender);
            appender.stop();
            logback.setLevel(previousLevel);
        }

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        assertEquals(1, discarded("known_non_notifying"));
        assertEquals(0, discarded("unsupported_type"));
        assertTrue(appender.list.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
                && event.getFormattedMessage().contains("CHALLENGE_CORRECTED")));
        assertTrue(appender.list.stream().noneMatch(event -> event.getLevel() == Level.WARN
                && event.getFormattedMessage().contains("CHALLENGE_CORRECTED")));
    }

    @Test
    void attemptStatusChangedIsKnownNonNotifying() throws Exception {
        EventEnvelope<String> statusChanged =
                new EventEnvelope<>(UUID.randomUUID(), "ATTEMPT_STATUS_CHANGED", 1, Instant.now(),
                        "tema-03-challenges-service", Organizations.ORG_A, "payload");
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(statusChanged);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        Logger logback = (Logger) LoggerFactory.getLogger(NotificationService.class);
        Level previousLevel = logback.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logback.setLevel(Level.DEBUG);
        logback.addAppender(appender);

        try {
            service.processEvent("json-attempt-status-changed", acknowledgment, CHALLENGES_ALLOWED);
        } finally {
            logback.detachAppender(appender);
            appender.stop();
            logback.setLevel(previousLevel);
        }

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        assertEquals(1, discarded("known_non_notifying"));
        assertEquals(0, discarded("unsupported_type"));
        assertTrue(appender.list.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
                && event.getFormattedMessage().contains("ATTEMPT_STATUS_CHANGED")));
        assertTrue(appender.list.stream().noneMatch(event -> event.getLevel() == Level.WARN
                && event.getFormattedMessage().contains("ATTEMPT_STATUS_CHANGED")));
    }

    @Test
    void keepsWarnAndUnsupportedMetricForUnknownEventType() throws Exception {
        EventEnvelope<String> unknown =
                new EventEnvelope<>(UUID.randomUUID(), "DATA_STALE_DETECTED", 1, Instant.now(), "unknown-service",
                        Organizations.ORG_A, "payload");
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(unknown);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        Logger logback = (Logger) LoggerFactory.getLogger(NotificationService.class);
        Level previousLevel = logback.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logback.setLevel(Level.DEBUG);
        logback.addAppender(appender);

        try {
            service.processEvent("json-unknown", acknowledgment, CHALLENGES_ALLOWED);
        } finally {
            logback.detachAppender(appender);
            appender.stop();
            logback.setLevel(previousLevel);
        }

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        assertEquals(1, discarded("unsupported_type"));
        assertEquals(0, discarded("known_non_notifying"));
        assertTrue(appender.list.stream().anyMatch(event -> event.getLevel() == Level.WARN
                && event.getFormattedMessage().contains("DATA_STALE_DETECTED")));
    }

    @Test
    void rejectsMalformedPayload() throws Exception {
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class)))
                .thenThrow(new JsonProcessingException("bad json") {
                });
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        assertThrows(IllegalArgumentException.class,
                () -> service.processEvent("json-c", acknowledgment, CHALLENGES_ALLOWED));
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void acksAndSkipsPersistingWhenRecipientFieldIsMissing() throws Exception {
        EventEnvelope<Map<String, Object>> noRecipientEnvelope =
                new EventEnvelope<>(eventId, "CHALLENGE_RESOLVED", 1, Instant.now(), "source", Organizations.ORG_A, Map.of());
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(noRecipientEnvelope);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-d", acknowledgment, Set.of("CHALLENGE_RESOLVED"));

        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acksAndSkipsPersistingWhenRecipientFieldIsMalformed() throws Exception {
        EventEnvelope<Map<String, Object>> malformedRecipientEnvelope = new EventEnvelope<>(eventId,
                "CHALLENGE_RESOLVED", 1, Instant.now(), "source", Organizations.ORG_A, Map.of("student_id", "not-a-uuid"));
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(malformedRecipientEnvelope);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-e", acknowledgment, Set.of("CHALLENGE_RESOLVED"));

        verify(notificationRepository, never()).save(any(Notification.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void skipsWhenTriggerIsUnknown() {
        when(triggerResolver.resolve("CHALLENGE_COMPLETED")).thenReturn(new TriggerRoutingDecision.Unknown());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-unknown", acknowledgment, CHALLENGES_ALLOWED);

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        verify(triggerSkipLogger).logSkipped(eventId, "CHALLENGE_COMPLETED", "source",
                TriggerSkipReason.TRIGGER_NOT_FOUND);
    }

    @Test
    void skipsWhenTriggerIsInactive() {
        when(triggerResolver.resolve("CHALLENGE_COMPLETED"))
                .thenReturn(new TriggerRoutingDecision.Inactive("CHALLENGE_COMPLETED"));
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-inactive", acknowledgment, CHALLENGES_ALLOWED);

        verify(acknowledgment).acknowledge();
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        verify(triggerSkipLogger).logSkipped(eventId, "CHALLENGE_COMPLETED", "source",
                TriggerSkipReason.TRIGGER_INACTIVE);
    }

    @Test
    void aiGovernanceAlertGoesToDocenteAndAdminsButNotTheStudent() throws Exception {
        UUID docenteId = UUID.randomUUID();
        List<UUID> recipients = processAndCaptureRecipients("AI_GOVERNANCE_ALERT",
                Map.of("student_id", recipientId.toString(), "docente_id", docenteId.toString(),
                        "admin_id", adminA.toString()),
                Set.of("AI_GOVERNANCE_ALERT"));

        assertEquals(List.of(docenteId, adminA), recipients);
    }

    @Test
    void rankingPercentileAlertGoesToStudentAndDocente() throws Exception {
        UUID docenteId = UUID.randomUUID();
        List<UUID> recipients = processAndCaptureRecipients("RANKING_PERCENTILE_REACHED",
                Map.of("student_id", recipientId.toString(), "docente_id", docenteId.toString(), "percentile", "P10"),
                CHALLENGES_ALLOWED_WITH_RANKING);

        assertEquals(List.of(recipientId, docenteId), recipients);
    }

    @Test
    void rankingAlertWithAnUnsupportedPercentileIsDiscarded() throws Exception {
        EventEnvelope<Map<String, Object>> event = new EventEnvelope<>(eventId, "RANKING_PERCENTILE_REACHED", 1,
                Instant.now(), "source",
                Organizations.ORG_A,
                Map.of("student_id", recipientId.toString(), "percentile", "P50"));
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(event);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-ranking", acknowledgment, CHALLENGES_ALLOWED_WITH_RANKING);

        verify(notificationRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
        Counter discarded = meterRegistry.find("notifications.event.discarded")
                .tag("reason", "unsupported_payload").counter();
        assertTrue(discarded != null && discarded.count() == 1.0);
    }

    @Test
    void activeTriggerRendersItsApprovedTemplate() throws Exception {
        when(templateEngine.render(eq("CHALLENGE_COMPLETED"), nullable(Map.class)))
                .thenReturn(RenderedNotification.success(
                        "CHALLENGE_COMPLETED", "TPL", 1, "Titulo plantilla", "Cuerpo plantilla"));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-rendered", acknowledgment, CHALLENGES_ALLOWED);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals("Titulo plantilla", captor.getValue().getTitle());
        assertEquals("Cuerpo plantilla", captor.getValue().getBody());
    }

    @Test
    void dataRetentionAlertGoesOnlyToAdmins() throws Exception {
        List<UUID> recipients = processAndCaptureRecipients("DATA_RETENTION_EXPIRING",
                Map.of("student_id", recipientId.toString(), "admin_id", adminA.toString()),
                Set.of("DATA_RETENTION_EXPIRING"));

        assertEquals(List.of(adminA), recipients);
    }

    @Test
    void preaviso90dConservacionGoesOnlyToAdmins() throws Exception {
        List<UUID> recipients = processAndCaptureRecipients("PREAVISO_90D_CONSERVACION",
                Map.of("cohort_name", "Cohorte 2021", "admin_id", adminA.toString()),
                Set.of("PREAVISO_90D_CONSERVACION"));

        assertEquals(List.of(adminA), recipients);
    }

    @Test
    void vencimiento5aConservacionGoesOnlyToAdmins() throws Exception {
        List<UUID> recipients = processAndCaptureRecipients("VENCIMIENTO_5A_CONSERVACION",
                Map.of("cohort_name", "Cohorte 2021", "admin_id", adminA.toString()),
                Set.of("VENCIMIENTO_5A_CONSERVACION"));

        assertEquals(List.of(adminA), recipients);
    }

    private List<UUID> processAndCaptureRecipients(final String eventType, final Map<String, Object> payload,
                                                   final Set<String> allowed) throws Exception {
        EventEnvelope<Map<String, Object>> event =
                new EventEnvelope<>(eventId, eventType, 1, Instant.now(), "source", Organizations.ORG_A, payload);
        when(objectMapper.readValue(anyString(), eq(EventEnvelope.class))).thenReturn(event);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent("json-policy", acknowledgment, allowed);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, atLeastOnce()).save(captor.capture());
        verify(processedEventGuard).claim(eq(eventId), anyString());
        verify(acknowledgment).acknowledge();
        return captor.getAllValues().stream().map(Notification::getRecipientId).toList();
    }

    @Test
    void listsOnePageOfUnreadNotificationsForRecipient() {
        Page<Notification> page = new PageImpl<>(List.of(NotificationFixtures.notification(
                UUID.randomUUID(), eventId, "CHALLENGE_COMPLETED", recipientId,
                new NotificationContent("title", "body", null), false, Instant.now())));
        when(notificationRepository.findByRecipientIdAndOrganizationIdAndReadIsFalseOrderByCreatedAtDesc(
                recipientId, Organizations.ORG_A, PageRequest.of(1, 20)))
                .thenReturn(page);

        assertSame(page, service.listUnread(recipientId, Organizations.ORG_A, PageRequest.of(1, 20)));
    }

    @Test
    void capsTheUnreadPageAndIgnoresTheRequestedSort() {
        when(notificationRepository.findByRecipientIdAndOrganizationIdAndReadIsFalseOrderByCreatedAtDesc(
                eq(recipientId), eq(Organizations.ORG_A), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.listUnread(recipientId, Organizations.ORG_A, PageRequest.of(0, 2000, Sort.by("title")));

        verify(notificationRepository).findByRecipientIdAndOrganizationIdAndReadIsFalseOrderByCreatedAtDesc(
                recipientId, Organizations.ORG_A, PageRequest.of(0, NotificationService.MAX_UNREAD_PAGE_SIZE));
    }

    @Test
    void listsHistoryForRecipient() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Notification> page = new PageImpl<>(List.of());
        when(notificationRepository.findByRecipientIdAndOrganizationIdOrderByCreatedAtDesc(
                recipientId, Organizations.ORG_A, pageable)).thenReturn(page);

        assertSame(page, service.listHistory(recipientId, Organizations.ORG_A, pageable));
    }

    @Test
    void marksNotificationReadWhenOwnedByRecipient() {
        UUID notificationId = UUID.randomUUID();
        Notification notification = NotificationFixtures.notification(notificationId, eventId, "CHALLENGE_COMPLETED", recipientId,
                new NotificationContent("title", "body", null), false, Instant.now());
        when(notificationRepository.findByIdAndRecipientIdAndOrganizationId(
                notificationId, recipientId, Organizations.ORG_A))
                .thenReturn(Optional.of(notification));

        service.markRead(notificationId, recipientId, Organizations.ORG_A);

        assertTrue(notification.isRead());
    }

    @Test
    void ignoresMarkReadForMissingOrNotOwnedNotification() {
        UUID notificationId = UUID.randomUUID();
        when(notificationRepository.findByIdAndRecipientIdAndOrganizationId(
                notificationId, recipientId, Organizations.ORG_A)).thenReturn(Optional.empty());

        service.markRead(notificationId, recipientId, Organizations.ORG_A);

        verify(notificationRepository).findByIdAndRecipientIdAndOrganizationId(
                notificationId, recipientId, Organizations.ORG_A);
    }

    @Test
    void acceptsTypedChallengeCompletedPayload() throws Exception {
        ChallengeCompletedPayload payload = new ChallengeCompletedPayload(recipientId.toString(), "ch-100", 95, 1);
        EventEnvelope<ChallengeCompletedPayload> typedEnvelope =
                new EventEnvelope<>(eventId, "CHALLENGE_COMPLETED", 1, Instant.now(), "source", Organizations.ORG_A, payload);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent(typedEnvelope, acknowledgment, CHALLENGES_ALLOWED);

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        assertEquals("CHALLENGE_COMPLETED", notificationCaptor.getValue().getEventType());
        verify(inAppChannel).send(notificationCaptor.getValue());
        verify(processedEventGuard).claim(eq(eventId), anyString());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void skipsWhenChallengeCompletedPayloadHasNullOrMalformedStudentId() {
        Acknowledgment ack1 = mock(Acknowledgment.class);
        ChallengeCompletedPayload nullStudent = new ChallengeCompletedPayload(null, "ch-100");
        EventEnvelope<ChallengeCompletedPayload> envNull =
                new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_COMPLETED", 1, Instant.now(), "source", Organizations.ORG_A, nullStudent);
        service.processEvent(envNull, ack1, CHALLENGES_ALLOWED);
        verify(ack1).acknowledge();

        Acknowledgment ack2 = mock(Acknowledgment.class);
        ChallengeCompletedPayload badStudent = new ChallengeCompletedPayload("not-a-uuid", "ch-100");
        EventEnvelope<ChallengeCompletedPayload> envBad =
                new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_COMPLETED", 1, Instant.now(), "source", Organizations.ORG_A, badStudent);
        service.processEvent(envBad, ack2, CHALLENGES_ALLOWED);
        verify(ack2).acknowledge();
    }

    @Test
    void skipsChallengeCompletedThatStillNamesTheStudentId() {
        EventEnvelope<Map<String, Object>> oldWire = new EventEnvelope<>(
                UUID.randomUUID(), "CHALLENGE_COMPLETED", 1, Instant.now(), "source",
                Organizations.ORG_A,
                Map.of("student_id", recipientId.toString(), "idUser", recipientId.toString()));
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.processEvent(oldWire, acknowledgment, CHALLENGES_ALLOWED);

        verify(notificationRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    private double discarded(final String reason) {
        Counter counter = meterRegistry.find("notifications.event.discarded").tag("reason", reason).counter();
        return counter == null ? 0 : counter.count();
    }
}
