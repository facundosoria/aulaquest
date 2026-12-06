package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.AttemptEnvironmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CON-600 problem mapping of the evidence read API. */
class EvidenceProblemsTest {

    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    @Test
    void mapsAnAbsentAttemptToNotFound() {
        Optional<ResponseEntity<ErrorApi>> response =
                EvidenceProblems.of(new EvidenceAttemptNotFoundException("a1"));

        assertTrue(response.isPresent());
        assertEquals(HttpStatus.NOT_FOUND, response.get().getStatusCode());
        assertEquals(TYPE_PREFIX + "attempt-not-found", response.get().getBody().getType());
        assertEquals("PRACTICAL_ATTEMPT_NOT_FOUND", response.get().getBody().getCode());
        assertEquals("The attempt a1 does not exist", response.get().getBody().getMessage());
    }

    @Test
    void mapsAnEventOutsideTheAttemptToNotFound() {
        Optional<ResponseEntity<ErrorApi>> response =
                EvidenceProblems.of(new EvidenceEventNotFoundException("e1"));

        assertTrue(response.isPresent());
        assertEquals(HttpStatus.NOT_FOUND, response.get().getStatusCode());
        assertEquals(TYPE_PREFIX + "event-not-found", response.get().getBody().getType());
        assertEquals("PRACTICAL_EVIDENCE_EVENT_NOT_FOUND", response.get().getBody().getCode());
    }

    @Test
    void mapsADisabledEnvironmentToARetryableServiceUnavailable() {
        Optional<ResponseEntity<ErrorApi>> response =
                EvidenceProblems.of(new AttemptEnvironmentDisabledException());

        assertTrue(response.isPresent());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.get().getStatusCode());
        assertEquals(TYPE_PREFIX + "assessment-disabled", response.get().getBody().getType());
        assertEquals("PRACTICAL_ASSESSMENT_DISABLED", response.get().getBody().getCode());
    }

    @Test
    void ignoresAFailureThatIsNotAnEvidenceProblem() {
        Optional<ResponseEntity<ErrorApi>> response = EvidenceProblems.of(new IllegalStateException("boom"));

        assertFalse(response.isPresent());
    }

    @Test
    void mapsAnAccessDenialToForbidden() {
        ResponseEntity<ErrorApi> response =
                EvidenceProblems.accessDenied(new AssessmentAccessDeniedException());

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(TYPE_PREFIX + "access-denied", response.getBody().getType());
        assertEquals("FORBIDDEN", response.getBody().getCode());
    }
}
