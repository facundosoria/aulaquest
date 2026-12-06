package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RecoveryChallengeRotationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.kafka.support.Acknowledgment;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code onChallengeClosureEvent}: evento de cierre v3 en su propio topic
 * ({@code challenges.events}), según
 * {@code docs/contracts/motor-desafios-evento-cierre.md}.
 */
@ExtendWith(MockitoExtension.class)
class ChallengeClosureEventListenerTest {

    @Mock
    private ProgressService progressService;

    @Mock
    private MessageSource messages;

    @Mock
    private RecoveryChallengeRotationService recoveryRotation;

    private Acknowledgment ack;

    private RoadmapEventListener listener;

    @BeforeEach
    void setUp() {
        ack = mock(Acknowledgment.class);
        listener = new RoadmapEventListener(progressService, null, new ObjectMapper(), messages,
                recoveryRotation);
        lenient().when(messages.getMessage(any(), any(), any(Locale.class))).thenReturn("log");
    }

    @Test
    void reversalRequestIsAcknowledgedWithoutTouchingProgress() {
        // Es un pedido: la XP se descuenta cuando responde Accounting.
        listener.onChallengeClosureEvent(closureJson("CHALLENGE_REVERSED", "NORMAL", "APPROVED", false, false, null), ack);

        verifyNoInteractions(progressService);
        verify(ack).acknowledge();
    }

    private static String closureJson(String eventType, String challengeType, String status,
                                       boolean addLive, boolean subtractLive, String closureReason) {
        return closureJson(eventType, challengeType, status, addLive, subtractLive, closureReason, null);
    }

    private static String closureJson(String eventType, String challengeType, String status,
                                       boolean addLive, boolean subtractLive, String closureReason,
                                       UUID nodeId) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "event_version": 1,
                  "timestamp": "2026-09-27T15:30:00Z",
                  "producer": "tema-03-challenges-service",
                  "payload": {
                    "resources": {
                      "coins": 100.00,
                      "xp": 250,
                      "add_live": %s,
                      "subtract_live": %s,
                      "active_item": []
                    },
                    "id_user": "%s",
                    "id_course": "%s",
                    "id_node": %s,
                    "id_attempt": "%s",
                    "challenge_id": "%s",
                    "challenge_version": 2,
                    "challenge_type": "%s",
                    "content_type": "PRACTICAL",
                    "difficulty": "MEDIUM",
                    "mandatory": true,
                    "performed_by_user_id": "%s",
                    "performed_by_role": "STUDENT",
                    "result": {
                      "status": %s,
                      "score": 86,
                      "completed_at": "2026-09-27T15:29:58Z",
                      "late": false,
                      "attempt_number": 1,
                      "resolution_time": 1420.0,
                      "started_at": "2026-09-27T14:55:10Z",
                      "submitted_at": "2026-09-27T15:18:50Z",
                      "approval_threshold": 60,
                      "max_attempts": 3,
                      "last_attempt": false,
                      "closure_reason": %s,
                      "closure_detail": null
                    }
                  }
                }
                """.formatted(UUID.randomUUID(), eventType, addLive, subtractLive, UUID.randomUUID(),
                UUID.randomUUID(), nodeId == null ? "null" : "\"" + nodeId + "\"",
                UUID.randomUUID(), UUID.randomUUID(), challengeType, UUID.randomUUID(),
                status == null ? "null" : "\"" + status + "\"",
                closureReason == null ? "null" : "\"" + closureReason + "\"");
    }

    @Test
    void normalChallengeApprovedIsRecordedWithXpAndPassed() {
        String json = closureJson("CHALLENGE_COMPLETED", "NORMAL", "APPROVED", false, false, null);
        UUID eventId = EventParser.parse(json).eventId();

        listener.onChallengeClosureEvent(json, ack);

        verify(progressService).recordResult(eq(eventId), argThat(result ->
                result.xp() == 250L && result.passed() && result.attemptNumber() == 1
                        && result.attemptId() != null && "APPROVED".equals(result.status())), eq(0L));
        verify(ack).acknowledge();
    }

    @Test
    void subtractLiveIsIgnoredRegardlessOfResourcesFlag() {
        // resources.addLive/subtractLive son de Accounting (agent.md §3.1b): Roadmap no los
        // procesa, sin importar challengeType ni si resources.subtractLive vino en true.
        String normalJson = closureJson("CHALLENGE_COMPLETED", "NORMAL", "DISAPPROVE", false, true, null);
        String livesJson = closureJson("CHALLENGE_COMPLETED", "LIVES", "DISAPPROVE", false, false, null);
        UUID normalId = EventParser.parse(normalJson).eventId();
        UUID livesId = EventParser.parse(livesJson).eventId();

        listener.onChallengeClosureEvent(normalJson, ack);
        listener.onChallengeClosureEvent(livesJson, ack);

        verify(progressService).recordResult(eq(normalId), argThat((ChallengeResult result) ->
                !result.subtractLive() && !result.passed()), eq(0L));
        verify(progressService).recordResult(eq(livesId), argThat((ChallengeResult result) ->
                !result.subtractLive() && !result.passed()), eq(0L));
    }

    @Test
    void eventFromAnotherProducerIsIgnored() {
        // Tema 05 (Practical) también publica en challenges.events.
        String json = closureJson("CHALLENGE_COMPLETED", "NORMAL", "APPROVED", false, false, null)
                .replace("tema-03-challenges-service", "tema-05-practical-service");

        assertDoesNotThrow(() -> listener.onChallengeClosureEvent(json, ack));

        verifyNoInteractions(progressService);
        verify(ack).acknowledge();
    }

    @Test
    void completedWithoutStatusGoesToDlt() {
        String json = closureJson("CHALLENGE_COMPLETED", "NORMAL", null, false, false, null);

        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json, ack));

        verifyNoInteractions(progressService);
        verify(ack, never()).acknowledge();
    }

    @Test
    void abortedEventIsLoggedWithoutTouchingProgress() {
        String json = closureJson("CHALLENGE_ABORTED", "NORMAL", null, false, false, "CANCELLED");

        assertDoesNotThrow(() -> listener.onChallengeClosureEvent(json, ack));

        verifyNoInteractions(progressService);
        verify(ack).acknowledge();
    }

    @Test
    void duplicateEventIsSwallowed() {
        String json = closureJson("CHALLENGE_COMPLETED", "NORMAL", "APPROVED", false, false, null);
        UUID eventId = EventParser.parse(json).eventId();
        doThrow(new DuplicateEventException("dup", null)).when(progressService)
                .recordResult(eq(eventId), any(), anyLong());

        assertDoesNotThrow(() -> listener.onChallengeClosureEvent(json, ack));

        verify(ack).acknowledge();
    }

    @Test
    void incompletePayloadGoesToDlt() {
        String json = "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"CHALLENGE_COMPLETED\","
                + "\"event_version\": 1,"
                + "\"timestamp\":\"2026-09-27T12:00:00Z\",\"producer\":\"tema-03-challenges-service\",\"payload\":{}}";

        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json, ack));

        verifyNoInteractions(progressService);
        verify(ack, never()).acknowledge();
    }

    @Test
    void eventWithTheFormerEngineProducerIsIgnored() {
        // El Motor publica como tema-03-challenges-service (contratos-kafka v5, tpi-roadmap#120).
        String json = closureJson("CHALLENGE_COMPLETED", "NORMAL", "APPROVED", false, false, null)
                .replace("tema-03-challenges-service", "THEME-02-CHALLENGE-ENGINE");

        assertDoesNotThrow(() -> listener.onChallengeClosureEvent(json, ack));

        verifyNoInteractions(progressService);
        verify(ack).acknowledge();
    }

    @Test
    void camelCasePayloadGoesToDlt() {
        String json = closureJson("CHALLENGE_COMPLETED", "NORMAL", "APPROVED", false, false, null)
                .replace("\"id_user\"", "\"userId\"")
                .replace("\"id_course\"", "\"courseId\"")
                .replace("\"challenge_id\"", "\"challengeId\"");

        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json, ack));

        verifyNoInteractions(progressService);
        verify(ack, never()).acknowledge();
    }

    @Test
    void livesClosureIsRecordedForRecoveryRotation() {
        UUID nodeId = UUID.randomUUID();
        String json = closureJson("CHALLENGE_COMPLETED", "LIVES", "DISAPPROVE", false, false, null, nodeId);
        UUID eventId = EventParser.parse(json).eventId();

        listener.onChallengeClosureEvent(json, ack);

        verify(progressService).recordResult(eq(eventId), any(ChallengeResult.class), eq(0L));
        verify(recoveryRotation).recordClosure(eq(eventId), argThat(payload -> nodeId.equals(payload.nodeId())));
        verify(ack).acknowledge();
    }

    @Test
    void abortedLivesClosureIsRecordedForRecoveryRotation() {
        UUID nodeId = UUID.randomUUID();
        String json = closureJson("CHALLENGE_ABORTED", "LIVES", null, false, false, "EXPIRED", nodeId);
        UUID eventId = EventParser.parse(json).eventId();

        listener.onChallengeClosureEvent(json, ack);

        verify(progressService, never()).recordResult(any(), any(), anyLong());
        verify(recoveryRotation).recordClosure(eq(eventId), argThat(payload -> nodeId.equals(payload.nodeId())));
        verify(ack).acknowledge();
    }
}
