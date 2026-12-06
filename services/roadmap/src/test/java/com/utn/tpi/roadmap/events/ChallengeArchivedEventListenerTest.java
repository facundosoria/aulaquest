package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.kafka.support.Acknowledgment;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * T-32.1 (HU-01 CA8): {@code CHALLENGE_ARCHIVED} del Motor en {@code challenges.events}
 * (issue #286 de G09) marca los nodos del desafío, sin pasar por el progreso.
 */
@ExtendWith(MockitoExtension.class)
class ChallengeArchivedEventListenerTest {

    private static final UUID CHALLENGE = UUID.fromString("3f2504e0-4f89-11d3-9a0c-0305e82c3301");

    private static final UUID ARCHIVED_BY = UUID.fromString("187be988-ad24-43b7-851e-d3a95bd75e22");

    @Mock
    private ProgressService progressService;

    @Mock
    private GraphService graphService;

    @Mock
    private MessageSource messages;

    private Acknowledgment ack;

    private RoadmapEventListener listener;

    @BeforeEach
    void setUp() {
        ack = mock(Acknowledgment.class);
        listener = new RoadmapEventListener(progressService, graphService, new ObjectMapper(), messages);
        lenient().when(messages.getMessage(any(), any(), any(Locale.class))).thenReturn("log");
    }

    private static String archivedJson(String producer, String payload) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "CHALLENGE_ARCHIVED",
                  "event_version": 1,
                  "timestamp": "2026-10-17T15:00:00Z",
                  "producer": "%s",
                  "payload": %s
                }
                """.formatted(UUID.randomUUID(), producer, payload);
    }

    private static String payload(String performedBy) {
        return """
                {
                  "challenge_id": "%s",
                  "archived_at": "2026-10-17T15:00:00Z"%s
                }
                """.formatted(CHALLENGE, performedBy == null ? "" : ",\n  \"performed_by_user_id\": \"" + performedBy + "\"");
    }

    @Test
    @DisplayName("la baja del desafío marca sus nodos con quien la hizo y confirma el offset")
    void archivedChallengeMarksItsNodes() {
        listener.onChallengeClosureEvent(archivedJson("tema-03-challenges-service", payload(ARCHIVED_BY.toString())),
                ack);

        verify(graphService).markChallengeUnavailable(CHALLENGE, ARCHIVED_BY);
        verifyNoInteractions(progressService);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("performed_by_user_id es opcional: sin él igual se marcan los nodos")
    void archivedWithoutAuthorStillMarks() {
        listener.onChallengeClosureEvent(archivedJson("tema-03-challenges-service", payload(null)), ack);

        verify(graphService).markChallengeUnavailable(CHALLENGE, null);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("sin challenge_id el evento es inválido y va a la DLT, sin marcar nada")
    void archivedWithoutChallengeIsRejected() {
        String json = archivedJson("tema-03-challenges-service", "{\"archived_at\": \"2026-10-17T15:00:00Z\"}");

        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json, ack));
        verifyNoInteractions(graphService);
    }

    @Test
    @DisplayName("una baja con archived_at inválido va a la DLT")
    void archivedWithInvalidTimestampIsRejected() {
        String json = archivedJson("tema-03-challenges-service",
                "{\"challenge_id\": \"" + CHALLENGE + "\", \"archived_at\": \"ayer\"}");

        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json, ack));
        verifyNoInteractions(graphService);
    }

    @Test
    @DisplayName("con el constructor de tests, sin grafo, la baja falla con un error claro y no con un NPE")
    void archivedWithoutGraphFailsClearly() {
        RoadmapEventListener withoutGraph = new RoadmapEventListener(progressService, new ObjectMapper(), messages);
        String json = archivedJson("tema-03-challenges-service", payload(null));

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> withoutGraph.onChallengeClosureEvent(json, ack));
        assertTrue(error.getMessage().contains("GraphService"));
    }

    @Test
    @DisplayName("el mismo event_type de otro productor del topic se ignora")
    void archivedFromAnotherProducerIsIgnored() {
        listener.onChallengeClosureEvent(archivedJson("tema-05-practical-service", payload(null)), ack);

        verifyNoInteractions(graphService);
        verify(ack).acknowledge();
    }
}
