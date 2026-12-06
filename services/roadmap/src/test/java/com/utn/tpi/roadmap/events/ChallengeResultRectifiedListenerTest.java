package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;
import org.springframework.kafka.support.Acknowledgment;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChallengeResultRectifiedListenerTest {
    private ProgressService progress;
    private MessageSource messages;
    private Acknowledgment ack;
    private RoadmapEventListener listener;

    @BeforeEach
    void setUp() {
        progress = mock(ProgressService.class);
        messages = mock(MessageSource.class);
        ack = mock(Acknowledgment.class);
        when(messages.getMessage(any(), any(), any(Locale.class))).thenReturn("log");
        listener = new RoadmapEventListener(progress, new ObjectMapper(), messages);
    }

    @Test
    void invalidPayloadIsNonRetryable() {
        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json(null, 2), ack));
        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json(-1, 2), ack));
        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json(85, 1), ack));
        verify(progress, never()).applyRectification(any(), any());
    }

    @Test
    void passesTheMinimumsWaiverToTheService() {
        listener.onChallengeClosureEvent(
                json(100, 2, ",\"required_minimums_met\":false,\"minimums_waived\":true"), ack);

        ArgumentCaptor<ChallengeResultRectifiedPayload> payload =
                ArgumentCaptor.forClass(ChallengeResultRectifiedPayload.class);
        verify(progress).applyRectification(any(), payload.capture());
        assertEquals(Boolean.TRUE, payload.getValue().minimumsWaived());
        assertTrue(payload.getValue().waivesMinimums());
    }

    @Test
    void anEmitterThatDoesNotSendTheWaiverKeepsWorking() {
        listener.onChallengeClosureEvent(json(100, 2), ack);

        ArgumentCaptor<ChallengeResultRectifiedPayload> payload =
                ArgumentCaptor.forClass(ChallengeResultRectifiedPayload.class);
        verify(progress).applyRectification(any(), payload.capture());
        assertNull(payload.getValue().minimumsWaived());
        assertFalse(payload.getValue().waivesMinimums());
    }

    private String json(Integer score, int revision) {
        return json(score, revision, "");
    }

    private String json(Integer score, int revision, String extraPayloadFields) {
        return """
                {"event_id":"%s","event_type":"CHALLENGE_RESULT_RECTIFIED","event_version":1,
                 "timestamp":"2026-10-01T10:00:00Z","producer":"tema-03-challenges-service",
                 "payload":{"id_user":"%s","id_course":"%s","id_attempt":"%s",
                 "challenge_id":"%s","result_revision":%d,"status":"APPROVED",
                 "score":%s,"target_experience":300%s}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), revision, score == null ? "null" : score.toString(), extraPayloadFields);
    }
}
