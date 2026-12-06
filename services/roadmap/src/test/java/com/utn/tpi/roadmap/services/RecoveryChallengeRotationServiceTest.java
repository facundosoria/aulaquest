package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.entities.RecoveryChallengeUseEntity;
import com.utn.tpi.roadmap.events.ChallengeClosurePayload;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeUseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Cada intento LIVES cerrado rota el nodo de recuperación una sola vez. */
@ExtendWith(MockitoExtension.class)
class RecoveryChallengeRotationServiceTest {

    @Mock
    private RecoveryChallengeUseRepository uses;

    private RecoveryChallengeRotationService service;

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID eventId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID courseCohortId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new RecoveryChallengeRotationService(uses);
    }

    @Test
    @DisplayName("registra un cierre LIVES con nodo e intento")
    void recordClosure_shouldSave_whenTheClosureIsALivesAttempt() throws Exception {
        ChallengeClosurePayload payload = payload("LIVES", nodeId, "2026-11-08T10:00:00Z");

        service.recordClosure(eventId, payload);

        ArgumentCaptor<RecoveryChallengeUseEntity> captor =
                ArgumentCaptor.forClass(RecoveryChallengeUseEntity.class);
        verify(uses).save(captor.capture());
        RecoveryChallengeUseEntity saved = captor.getValue();
        assertEquals(eventId, saved.getEventId());
        assertEquals(attemptId, saved.getAttemptId());
        assertEquals(studentId, saved.getStudentId());
        assertEquals(courseCohortId, saved.getCourseCohortId());
        assertEquals(nodeId, saved.getNodeId());
        assertEquals(challengeId, saved.getChallengeId());
        // El cierre del evento, no la hora del INSERT: ordena la rotación.
        assertEquals(Instant.parse("2026-11-08T10:00:00Z"), saved.getUsedAt());
    }

    @Test
    @DisplayName("sin completed_at usa el momento en que se recibió el cierre")
    void recordClosure_shouldUseTheReceptionTime_whenTheClosureHasNoCompletedAt() throws Exception {
        Instant before = Instant.now();

        service.recordClosure(eventId, payload("LIVES", nodeId, null));

        ArgumentCaptor<RecoveryChallengeUseEntity> captor =
                ArgumentCaptor.forClass(RecoveryChallengeUseEntity.class);
        verify(uses).save(captor.capture());
        assertFalse(captor.getValue().getUsedAt().isBefore(before));
    }

    @Test
    @DisplayName("registra también un cierre ABORTED: el intento fallido rota igual")
    void recordClosure_shouldSave_whenTheLivesAttemptWasAborted() throws Exception {
        ChallengeClosurePayload payload = abortedPayload(nodeId, "2026-11-08T10:00:00Z");
        // El cierre abortado no trae veredicto: solo el motivo del cierre.
        assertNull(payload.result().status());

        service.recordClosure(eventId, payload);

        verify(uses).save(any(RecoveryChallengeUseEntity.class));
    }

    @Test
    @DisplayName("un intento NORMAL no rota el nodo de recuperación")
    void recordClosure_shouldIgnore_whenTheAttemptIsNotLives() throws Exception {
        service.recordClosure(eventId, payload("NORMAL", nodeId, null));

        verify(uses, never()).save(any(RecoveryChallengeUseEntity.class));
    }

    @Test
    @DisplayName("un cierre sin nodo no rota un nodo de recuperación")
    void recordClosure_shouldIgnore_whenTheClosureHasNoNode() throws Exception {
        service.recordClosure(eventId, payload("LIVES", null, null));

        verify(uses, never()).save(any(RecoveryChallengeUseEntity.class));
    }

    @Test
    @DisplayName("el evento ya procesado no rota dos veces")
    void recordClosure_shouldIgnore_whenTheEventWasAlreadyRecorded() throws Exception {
        when(uses.existsByEventId(eventId)).thenReturn(true);

        service.recordClosure(eventId, payload("LIVES", nodeId, null));

        verify(uses, never()).save(any(RecoveryChallengeUseEntity.class));
    }

    @Test
    @DisplayName("el intento ya rotado no rota dos veces con otro evento")
    void recordClosure_shouldIgnore_whenTheAttemptWasAlreadyRecorded() throws Exception {
        when(uses.existsByAttemptId(attemptId)).thenReturn(true);

        service.recordClosure(eventId, payload("LIVES", nodeId, null));

        verify(uses, never()).save(any(RecoveryChallengeUseEntity.class));
    }

    private ChallengeClosurePayload payload(String challengeType, UUID node, String completedAt)
            throws Exception {
        return payload(challengeType, node, completedAt, "APPROVED", null);
    }

    private ChallengeClosurePayload abortedPayload(UUID node, String completedAt) throws Exception {
        return payload("LIVES", node, completedAt, null, "EXPIRED");
    }

    private ChallengeClosurePayload payload(String challengeType, UUID node, String completedAt,
            String status, String closureReason) throws Exception {
        String json = """
                {
                  "resources": {"coins": 0, "xp": 0, "add_live": false, "subtract_live": false, "active_item": []},
                  "id_user": "%s",
                  "id_course": "%s",
                  "id_node": %s,
                  "id_attempt": "%s",
                  "challenge_id": "%s",
                  "challenge_version": 1,
                  "challenge_type": "%s",
                  "content_type": "PRACTICAL",
                  "difficulty": "MEDIUM",
                  "mandatory": true,
                  "performed_by_user_id": "%s",
                  "performed_by_role": "STUDENT",
                  "result": {
                    "status": %s,
                    "score": 80,
                    "completed_at": %s,
                    "late": false,
                    "attempt_number": null,
                    "resolution_time": 10.0,
                    "started_at": null,
                    "submitted_at": null,
                    "approval_threshold": 60,
                    "max_attempts": 3,
                    "last_attempt": false,
                    "closure_reason": %s,
                    "closure_detail": null
                  }
                }
                """.formatted(studentId, courseCohortId,
                node == null ? "null" : "\"" + node + "\"", attemptId, challengeId, challengeType,
                studentId, status == null ? "null" : "\"" + status + "\"",
                completedAt == null ? "null" : "\"" + completedAt + "\"",
                closureReason == null ? "null" : "\"" + closureReason + "\"");
        return mapper.readValue(json, ChallengeClosurePayload.class);
    }
}
