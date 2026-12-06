package com.utn.socialnotifications.notifications.terms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.terms.ActiveUserDirectory.ActiveUserPage;
import com.utn.socialnotifications.notifications.terms.TermsFanOutWriter.TermsNotice;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerGate;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerRoutingDecision;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class TermsNotificationServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final UUID USER_A = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID USER_B = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");
    private static final UUID USER_C = UUID.fromString("11111111-2222-4333-8444-555555555555");

    private final TriggerGate triggerGate = mock(TriggerGate.class);
    private final NotificationTemplateEngine templateEngine = mock(NotificationTemplateEngine.class);
    private final ActiveUserDirectory directory = mock(ActiveUserDirectory.class);
    private final UserDirectoryService userDirectory = Organizations.acceptingDirectory();
    private final TermsFanOutWriter writer = mock(TermsFanOutWriter.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final TermsNotificationService service = new TermsNotificationService(
            triggerGate, templateEngine, directory, writer, MAPPER, meterRegistry,
            new TermsFanOutConfiguration(userDirectory, 2));

    @BeforeEach
    void setUp() {
        when(triggerGate.route(any())).thenReturn(Optional.of(
                new TriggerRoutingDecision.Active("T", "TPL", TriggerChannel.IN_APP)));
        when(templateEngine.render(any(), anyMap())).thenAnswer(invocation -> RenderedNotification.success(
                invocation.getArgument(0), "TPL_" + invocation.getArgument(0), 1, "title", "body"));
        when(directory.isConfigured()).thenReturn(true);
        when(directory.fetch(0, 2, Organizations.ORG_A)).thenReturn(new ActiveUserPage(List.of(USER_A, USER_B), false));
        when(directory.fetch(1, 2, Organizations.ORG_A)).thenReturn(new ActiveUserPage(List.of(USER_C), true));
    }

    @Test
    void scheduledFansOutEveryPageToTheProfile() throws Exception {
        EventEnvelope<JsonNode> envelope = envelope("TERMS_VERSION_SCHEDULED",
                "{\"version_code\":\"v2\",\"effective_from\":\"2026-10-16T09:00:00.000Z\"}");

        service.handle(envelope);

        ArgumentCaptor<TermsNotice> notice = ArgumentCaptor.forClass(TermsNotice.class);
        verify(writer).writePage(eq(List.of(USER_A, USER_B)), eq(Organizations.ORG_A), notice.capture());
        verify(writer).writePage(eq(List.of(USER_C)), eq(Organizations.ORG_A), any());
        assertEquals(envelope.eventId(), notice.getValue().eventId());
        assertEquals("TERMS_VERSION_SCHEDULED", notice.getValue().notificationType());
        assertEquals("v2", notice.getValue().versionCode());
        assertEquals("/profile", notice.getValue().targetUrl());
        verify(templateEngine).render(eq("TERMS_VERSION_SCHEDULED"), anyMap());
        verify(writer, never()).archive(any(), any(), any());
    }

    @Test
    void cancellationArchivesTheScheduledNoticesAndSendsItsOwnNotice() throws Exception {
        service.handle(envelope("TERMS_VERSION_SCHEDULE_CANCELLED", "{\"version_code\":\"v2\"}"));

        InOrder order = inOrder(writer);
        order.verify(writer).archive("TERMS_VERSION_SCHEDULED", "v2", Organizations.ORG_A);
        order.verify(writer, times(2)).writePage(any(), eq(Organizations.ORG_A), any());
        verify(templateEngine).render(eq("TERMS_VERSION_SCHEDULE_CANCELLED"), anyMap());
    }

    @Test
    void publishedPicksTheTemplateFromRequiresApproval() throws Exception {
        service.handle(envelope("TERMS_VERSION_PUBLISHED", "{\"version_code\":\"v2\",\"requires_approval\":true}"));
        service.handle(envelope("TERMS_VERSION_PUBLISHED", "{\"version_code\":\"v3\",\"requires_approval\":false}"));

        verify(templateEngine).render(eq("TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL"), anyMap());
        verify(templateEngine).render(eq("TERMS_VERSION_PUBLISHED"), anyMap());
    }

    @Test
    void enforcementSendsUsersToTheTermsGate() throws Exception {
        service.handle(envelope("TERMS_VERSION_ENFORCEMENT_REACHED", "{\"version_code\":\"v2\"}"));

        ArgumentCaptor<TermsNotice> notice = ArgumentCaptor.forClass(TermsNotice.class);
        verify(writer, times(2)).writePage(any(), eq(Organizations.ORG_A), notice.capture());
        assertEquals("/accept-terms", notice.getValue().targetUrl());
    }

    @Test
    void missingVersionCodeIsSkipped() throws Exception {
        service.handle(envelope("TERMS_VERSION_SCHEDULE_CANCELLED", "{}"));

        verify(writer, never()).archive(any(), any(), any());
        verify(writer, never()).writePage(any(), any(), any());
    }

    @Test
    void inactiveTriggerSkipsEverything() throws Exception {
        when(triggerGate.route(any())).thenReturn(Optional.empty());

        service.handle(envelope("TERMS_VERSION_SCHEDULE_CANCELLED", "{\"version_code\":\"v2\"}"));

        verify(writer, never()).archive(any(), any(), any());
        verify(writer, never()).writePage(any(), any(), any());
    }

    @Test
    void unconfiguredDirectorySkipsTheFanOutButStillArchives() throws Exception {
        when(directory.isConfigured()).thenReturn(false);

        service.handle(envelope("TERMS_VERSION_SCHEDULE_CANCELLED", "{\"version_code\":\"v2\"}"));

        verify(writer).archive("TERMS_VERSION_SCHEDULED", "v2", Organizations.ORG_A);
        verify(writer, never()).writePage(any(), any(), any());
        verify(directory, never()).fetch(anyInt(), anyInt(), any());
        assertEquals(1.0, meterRegistry.counter("notifications.terms.fanout.skipped",
                "event_type", "TERMS_VERSION_SCHEDULE_CANCELLED").count());
    }

    @Test
    void missingTemplateSkipsTheFanOut() throws Exception {
        when(templateEngine.render(any(), anyMap())).thenReturn(RenderedNotification.notFound("X"));

        service.handle(envelope("TERMS_VERSION_PUBLISHED", "{\"version_code\":\"v2\"}"));

        verify(writer, never()).writePage(any(), any(), any());
    }

    private static EventEnvelope<JsonNode> envelope(final String eventType, final String payload) throws Exception {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, 1, Instant.parse("2026-10-16T09:00:00Z"),
                "tema-01-users-service", Organizations.ORG_A, MAPPER.readTree(payload));
    }
}
