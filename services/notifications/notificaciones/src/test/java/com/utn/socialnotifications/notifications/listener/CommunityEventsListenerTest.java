package com.utn.socialnotifications.notifications.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.service.NotificationComposer;
import com.utn.socialnotifications.notifications.service.NotificationRecipientResolver;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.notifications.service.ProcessedEventGuard;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerGate;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerRoutingDecision;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.kafka.support.Acknowledgment;

class CommunityEventsListenerTest {

    private static final Set<String> COMMUNITY_ALLOWED = Set.of(
            "COMMUNITY_ANSWER_RECEIVED",
            "COMMUNITY_COMMENT_RECEIVED",
            "COMMUNITY_ANSWER_ACCEPTED",
            "COMMUNITY_CONTENT_MODERATED",
            "COMMUNITY_AGENT_REPLY_READY",
            "COMMUNITY_REPORTS_PENDING_REMINDER",
            "COMMUNITY_TEACHER_VALIDATION_CHANGED",
            "COMMUNITY_REPORT_REVIEWED",
            "COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED",
            "COMMUNITY_CONTENT_EDITED",
            "COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED",
            "COMMUNITY_REPORT_CREATED");

    private final NotificationService notificationService = mock(NotificationService.class);
    private final CommunityEventsListener listener = new CommunityEventsListener(notificationService);

    @Test
    void allowsCommunityNotificationTypes() {
        assertEquals(COMMUNITY_ALLOWED, CommunityEventsListener.COMMUNITY_ALLOWED_TYPES);
    }

    @Test
    void rawPayloadRoutesToNotificationServiceWithCommunityAllowlist() {
        Acknowledgment ack = mock(Acknowledgment.class);

        listener.onCommunityEvent("{\"event_type\":\"COMMUNITY_ANSWER_RECEIVED\"}", ack);

        verify(notificationService).processEvent(
                "{\"event_type\":\"COMMUNITY_ANSWER_RECEIVED\"}", ack, COMMUNITY_ALLOWED);
    }

    @Test
    void envelopeRoutesToNotificationServiceWithCommunityAllowlist() {
        Acknowledgment ack = mock(Acknowledgment.class);
        EventEnvelope<?> envelope = EventEnvelope.create(
                "COMMUNITY_ANSWER_ACCEPTED", "tema-08-community-service", Organizations.ORG_A, Map.of());

        listener.onCommunityEvent(envelope, ack);

        verify(notificationService).processEvent(envelope, ack, COMMUNITY_ALLOWED);
    }

    @Test
    void communityReportCreatedFromCommunityServiceIsAcceptedAndRoutesProperly() throws Exception {
        String raw = new ClassPathResource("contracts/community_report_created.json")
                .getContentAsString(StandardCharsets.UTF_8);
        Acknowledgment ack = mock(Acknowledgment.class);

        listener.onCommunityEvent(raw, ack);

        verify(notificationService).processEvent(raw, ack, COMMUNITY_ALLOWED);
    }

    @Test
    void communityReportCreatedEndToEndProcessingDoesNotDiscardAndGeneratesNotification() throws Exception {
        String raw = new ClassPathResource("contracts/community_report_created.json")
                .getContentAsString(StandardCharsets.UTF_8);
        ObjectMapper mapper = new ObjectMapper()
                .setPropertyNamingStrategy(com.fasterxml.jackson.databind.PropertyNamingStrategies.SNAKE_CASE)
                .findAndRegisterModules();

        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        ProcessedEventGuard processedEventGuard = mock(ProcessedEventGuard.class);
        InAppChannel inAppChannel = mock(InAppChannel.class);
        MeterRegistry meterRegistry = new SimpleMeterRegistry();
        TriggerGate triggerGate = mock(TriggerGate.class);
        NotificationTemplateEngine templateEngine = mock(NotificationTemplateEngine.class);

        when(processedEventGuard.claim(any(), any())).thenReturn(true);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        when(triggerGate.route(any())).thenReturn(Optional.of(
                new TriggerRoutingDecision.Active("COMMUNITY_REPORT_CREATED", "TPL_COMMUNITY_REPORT_CREATED", TriggerChannel.IN_APP)));

        when(templateEngine.render(eq("COMMUNITY_REPORT_CREATED"), any())).thenReturn(
                RenderedNotification.success(
                        "COMMUNITY_REPORT_CREATED",
                        "TPL_COMMUNITY_REPORT_CREATED",
                        1,
                        "Nuevo reporte de contenido",
                        "Se ha reportado un contenido de tipo POST por el siguiente motivo: Lenguaje inapropiado y ofensivo. Revisalo en: /courses/community/reports/1"));

        NotificationRecipientResolver recipientResolver = new NotificationRecipientResolver(Organizations.acceptingDirectory());
        NotificationComposer composer = new NotificationComposer(recipientResolver, templateEngine, mapper);

        NotificationService realService = new NotificationService(
                notificationRepository,
                processedEventGuard,
                inAppChannel,
                mapper,
                meterRegistry,
                triggerGate,
                composer);

        CommunityEventsListener listenerWithRealService = new CommunityEventsListener(realService);
        Acknowledgment ack = mock(Acknowledgment.class);

        listenerWithRealService.onCommunityEvent(raw, ack);

        // 1. Verify Kafka acknowledgment
        verify(ack).acknowledge();

        // 2. Verify it was NOT classified as unsupported_type or any discard
        assertNull(meterRegistry.find("notifications.event.discarded")
                .tag("reason", "unsupported_type")
                .counter());

        // 3. Verify notification persisted with expected recipient and metadata
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification saved = captor.getValue();

        assertNotNull(saved);
        assertEquals("COMMUNITY_REPORT_CREATED", saved.getEventType());
        assertEquals(UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030"), saved.getRecipientId());
        assertEquals("Nuevo reporte de contenido", saved.getTitle());
        assertTrue(saved.getBody().contains("POST"));
        assertTrue(saved.getBody().contains("Lenguaje inapropiado"));
        assertTrue(saved.getMetadata().contains("report_id"));
        assertTrue(saved.getMetadata().contains("target_url"));

        // 4. Verify in-app delivery and idempotency registration
        verify(inAppChannel).send(saved);
        verify(processedEventGuard).claim(any(), any());
    }
}
