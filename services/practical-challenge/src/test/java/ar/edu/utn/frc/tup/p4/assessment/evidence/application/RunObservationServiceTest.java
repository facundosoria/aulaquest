package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationRequest;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationResponse;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The idempotent registration of an observed run as a SERVER fact (TML-003). */
class RunObservationServiceTest {

    private static final UUID SESSION = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final Instant NOW = Instant.parse("2026-10-09T20:00:00Z");

    private final JdbcServerEventAppender serverEvents = mock(JdbcServerEventAppender.class);

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);

    private final RunObservationService service =
            new RunObservationService(serverEvents, events, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void storesTheRunAsAServerFactWithTheClientPayloadShape() {
        when(serverEvents.lockSession(SESSION)).thenReturn(true);
        when(events.findObservedRunAt(SESSION, "run-1")).thenReturn(Optional.empty());

        RunObservationResponse response = service.observe(SESSION, request());

        assertThat(response.runId()).isEqualTo("run-1");
        assertThat(response.observedAt()).isEqualTo(NOW);
        ArgumentCaptor<ObjectNode> payload = ArgumentCaptor.forClass(ObjectNode.class);
        verify(serverEvents).append(eq(SESSION), eq("RUN_FINISHED"), eq("RUN_OBSERVER"), payload.capture(),
                eq(NOW));
        assertThat(payload.getValue().path("runId").asString()).isEqualTo("run-1");
        assertThat(payload.getValue().path("kind").asString()).isEqualTo("TEST");
        assertThat(payload.getValue().path("imageDigest").asString()).isEqualTo("sha256:abc");
        assertThat(payload.getValue().path("exitCode").asInt()).isZero();
        assertThat(payload.getValue().path("testSummary").path("passed").asInt()).isEqualTo(5);
    }

    @Test
    void aRepeatedRunKeepsItsFirstObservation() {
        Instant first = Instant.parse("2026-10-09T19:00:00Z");
        when(serverEvents.lockSession(SESSION)).thenReturn(true);
        when(events.findObservedRunAt(SESSION, "run-1")).thenReturn(Optional.of(first));

        RunObservationResponse response = service.observe(SESSION, request());

        assertThat(response.observedAt()).isEqualTo(first);
        verify(serverEvents, never()).append(any(), any(), any(), any(), any());
    }

    @Test
    void aMissingSessionIsRejected() {
        when(serverEvents.lockSession(SESSION)).thenReturn(false);

        assertThatThrownBy(() -> service.observe(SESSION, request()))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(events);
    }

    private RunObservationRequest request() {
        return new RunObservationRequest("run-1", "TEST", "maven", "sha256:abc", "mvn test", 0, 1200L, "EXIT",
                new RunObservationRequest.TestSummary(5, 0, 1));
    }
}
