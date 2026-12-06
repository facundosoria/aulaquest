package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.RunObservationService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationRequest;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The session route that registers an observed run (TML-003). */
class RunObservationControllerTest {

    private static final UUID SESSION = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final RunObservationService service = mock(RunObservationService.class);

    private final RunObservationController controller = new RunObservationController(service);

    @Test
    void registersTheRunOfTheSessionOfTheToken() {
        RunObservationResponse expected = new RunObservationResponse("run-1", Instant.parse("2026-10-09T20:00:00Z"));
        when(service.observe(eq(SESSION), any())).thenReturn(expected);

        ResponseEntity<RunObservationResponse> response =
                controller.observe(SESSION, request(), principal(SESSION));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).isEqualTo(expected);
    }

    @Test
    void rejectsASessionThatIsNotTheTokens() {
        assertThatThrownBy(() -> controller.observe(SESSION, request(), principal(UUID.randomUUID())))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        verifyNoInteractions(service);
    }

    private SessionPrincipal principal(UUID sessionId) {
        return new SessionPrincipal(sessionId, "attempt-1", "student-1", "key", "spki",
                Set.of(SessionScope.INGEST));
    }

    private RunObservationRequest request() {
        return new RunObservationRequest("run-1", "TEST", "maven", "sha256:abc", "mvn test", 0, 1200L, "EXIT",
                new RunObservationRequest.TestSummary(5, 0, 1));
    }
}
