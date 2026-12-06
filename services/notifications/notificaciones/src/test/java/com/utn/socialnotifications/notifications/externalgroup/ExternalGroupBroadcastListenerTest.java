package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class ExternalGroupBroadcastListenerTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    private final CourseExternalBroadcastRepository sent = mock(CourseExternalBroadcastRepository.class);
    private final ExternalGroupBroadcaster broadcaster = mock(ExternalGroupBroadcaster.class);
    private final Acknowledgment acknowledgment = mock(Acknowledgment.class);
    private final CourseProjectionRepository courses = mock(CourseProjectionRepository.class);
    private final ExternalGroupBroadcastListener listener =
            new ExternalGroupBroadcastListener(mapper, sent, broadcaster, courses);

    @BeforeEach
    void settledDelivery() {
        when(broadcaster.publish(any(), any(), any(), anyBoolean(), anyBoolean())).thenReturn(true);
    }

    @Test
    void aBroadcastOfAnotherOrganizationNeverReachesTheCourseGroup() throws Exception {
        UUID courseId = UUID.randomUUID();
        when(courses.findById(courseId)).thenReturn(Optional.of(
                new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now())));
        var payload = mapper.createObjectNode().put("course_id", courseId.toString()).put("body", "hola");
        payload.set("channels", mapper.createArrayNode().add("TELEGRAM"));
        String raw = mapper.writeValueAsString(new EventEnvelope<>(
                UUID.randomUUID(), ExternalGroupBroadcastListener.EVENT_TYPE, 1,
                Instant.parse("2026-10-02T12:00:00Z"), "tema-11-chat", Organizations.ORG_B, payload));

        listener.onEvent(raw, acknowledgment);

        verify(broadcaster, never()).publish(any(), any(), any(), anyBoolean(), anyBoolean());
        verify(sent, never()).save(any(CourseExternalBroadcast.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void publishesTheCourseOnce() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        var payload = mapper.createObjectNode()
                .put("course_id", courseId.toString())
                .put("body", "hola");
        payload.set("channels", mapper.createArrayNode().add("TELEGRAM").add("DISCORD"));
        String raw = mapper.writeValueAsString(new EventEnvelope<>(
                eventId, ExternalGroupBroadcastListener.EVENT_TYPE, 1, Instant.parse("2026-10-02T12:00:00Z"),
                "tema-11-chat", Organizations.ORG_A, payload));

        listener.onEvent(raw, acknowledgment);

        verify(broadcaster).publish(eventId, courseId, "hola", true, true);
        verify(sent).save(any(CourseExternalBroadcast.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void publishesWhenTheCourseIdIsSnakeCase() throws Exception {
        UUID courseId = UUID.randomUUID();
        var payload = mapper.createObjectNode()
                .put("course_id", courseId.toString())
                .put("body", "hola grupo");
        payload.set("channels", mapper.createArrayNode().add("TELEGRAM"));
        String raw = mapper.writeValueAsString(new EventEnvelope<>(
                UUID.randomUUID(), ExternalGroupBroadcastListener.EVENT_TYPE, 1,
                Instant.parse("2026-10-02T12:00:00Z"), "tema-11-chat", Organizations.ORG_A, payload));

        listener.onEvent(raw, acknowledgment);

        verify(broadcaster).publish(any(), eq(courseId), eq("hola grupo"), eq(true), eq(false));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aRepeatedEventIsNotPostedAgain() throws Exception {
        UUID eventId = UUID.randomUUID();
        when(sent.existsById(new CourseExternalBroadcastId(eventId, CourseExternalBroadcast.CONSUMER)))
                .thenReturn(true);
        var payload = mapper.createObjectNode().put("course_id", UUID.randomUUID().toString()).put("body", "hola");
        payload.set("channels", mapper.createArrayNode().add("TELEGRAM"));
        String raw = mapper.writeValueAsString(new EventEnvelope<>(
                eventId, ExternalGroupBroadcastListener.EVENT_TYPE, 1, Instant.parse("2026-10-02T12:00:00Z"),
                "tema-11-chat", Organizations.ORG_A, payload));

        listener.onEvent(raw, acknowledgment);

        verify(broadcaster, never()).publish(any(), any(), any(), anyBoolean(), anyBoolean());
        verify(sent, never()).save(any(CourseExternalBroadcast.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresABellEvent() throws Exception {
        String raw = mapper.writeValueAsString(EventEnvelope.create("CHAT_MESSAGE_SENT", "tema-11-chat",
                Organizations.ORG_A,
                mapper.createObjectNode().put("body", "hola")));

        listener.onEvent(raw, acknowledgment);

        verify(broadcaster, never()).publish(any(), any(), any(), anyBoolean(), anyBoolean());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aFailedDeliveryIsNotMarkedSent() throws Exception {
        when(broadcaster.publish(any(), any(), any(), anyBoolean(), anyBoolean())).thenReturn(false);
        UUID courseId = UUID.randomUUID();
        var payload = mapper.createObjectNode().put("course_id", courseId.toString()).put("body", "hola");
        payload.set("channels", mapper.createArrayNode().add("DISCORD"));
        String raw = mapper.writeValueAsString(new EventEnvelope<>(
                UUID.randomUUID(), ExternalGroupBroadcastListener.EVENT_TYPE, 1,
                Instant.parse("2026-10-02T12:00:00Z"), "tema-11-chat", Organizations.ORG_A, payload));

        assertThrows(ExternalDeliveryPending.class, () -> listener.onEvent(raw, acknowledgment));

        verify(sent, never()).save(any(CourseExternalBroadcast.class));
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void ignores_blank_malformed_or_unsupported_version_payloads() throws Exception {
        String unsupportedVersion = mapper.writeValueAsString(new EventEnvelope<>(
                UUID.randomUUID(), ExternalGroupBroadcastListener.EVENT_TYPE, 2, Instant.now(),
                "tema-11-chat", Organizations.ORG_A, mapper.createObjectNode()));

        listener.onEvent(" ", acknowledgment);
        listener.onEvent("{ bad-json", acknowledgment);
        listener.onEvent(unsupportedVersion, acknowledgment);

        verify(broadcaster, never()).publish(any(), any(), any(), anyBoolean(), anyBoolean());
        verify(sent, never()).save(any(CourseExternalBroadcast.class));
        verify(acknowledgment, times(3)).acknowledge();
    }

    @Test
    void missing_or_invalid_payload_is_published_as_empty_request_and_marked_sent() throws Exception {
        UUID eventId = UUID.randomUUID();
        var payload = mapper.createObjectNode()
                .put("course_id", "not-a-uuid")
                .put("body", "hola");
        String raw = mapper.writeValueAsString(new EventEnvelope<>(
                eventId, ExternalGroupBroadcastListener.EVENT_TYPE, 1, Instant.now(), "tema-11-chat", Organizations.ORG_A, payload));

        listener.onEvent(raw, acknowledgment);

        verify(broadcaster).publish(eventId, null, "hola", false, false);
        verify(sent).save(any(CourseExternalBroadcast.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void event_without_id_is_not_stored_for_idempotency() throws Exception {
        UUID courseId = UUID.randomUUID();
        var payload = mapper.createObjectNode()
                .put("course_id", courseId.toString())
                .put("body", "hola");
        payload.set("channels", mapper.createArrayNode().add("telegram"));
        String raw = mapper.writeValueAsString(new EventEnvelope<>(
                null, ExternalGroupBroadcastListener.EVENT_TYPE, 1, Instant.now(), "tema-11-chat", Organizations.ORG_A, payload));

        listener.onEvent(raw, acknowledgment);

        verify(broadcaster).publish(null, courseId, "hola", true, false);
        verify(sent, never()).save(any(CourseExternalBroadcast.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aPollBindsOnlyAValidCode() {
        TelegramChannel telegram = mock(TelegramChannel.class);
        CourseExternalGroupService groups = mock(CourseExternalGroupService.class);
        when(telegram.isConfigured()).thenReturn(true);
        when(telegram.poll(0)).thenReturn(List.of(
                new TelegramChannel.TelegramUpdate(4, "stolen", "-50"),
                new TelegramChannel.TelegramUpdate(5, "ok", "-99")));
        when(groups.confirmBind("stolen", "-50")).thenReturn(Optional.empty());
        UUID courseId = UUID.randomUUID();
        when(groups.confirmBind("ok", "-99")).thenReturn(Optional.of(courseId));
        when(telegram.createJoinRequestInvite("-99")).thenReturn("https://t.me/+curso");
        TelegramBindPoller poller = new TelegramBindPoller(telegram, groups);

        poller.poll();

        verify(groups).saveTelegramInvite(courseId, "https://t.me/+curso");
        verify(groups, never()).saveTelegramInvite(org.mockito.ArgumentMatchers.eq(courseId),
                org.mockito.ArgumentMatchers.eq("https://t.me/+stolen"));
    }
}
