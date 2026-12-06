package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.AttemptEnvironmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

/**
 * The CON-600 answers of the evidence read API, in one place.
 */
@SuppressWarnings("PMD.CommentSize")
final class EvidenceProblems {

    private EvidenceProblems() {
    }

    /**
     * Gives the response for a failure of an evidence read.
     * @param failure the exception thrown while reading evidence
     * @return the problem+json response, or empty when it is not an evidence failure
     */
    static Optional<ResponseEntity<ErrorApi>> of(RuntimeException failure) {
        if (failure instanceof EvidenceAttemptNotFoundException) {
            return Optional.of(ProblemResponses.coded(HttpStatus.NOT_FOUND,
                    PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, failure.getMessage()));
        }
        if (failure instanceof EvidenceEventNotFoundException) {
            return Optional.of(ProblemResponses.coded(HttpStatus.NOT_FOUND,
                    PracticalErrorCode.PRACTICAL_EVIDENCE_EVENT_NOT_FOUND, failure.getMessage()));
        }
        if (failure instanceof AttemptEnvironmentDisabledException) {
            // TML-026, CON-600: retryable. 503 tells the client it is temporary and it keeps its token.
            return Optional.of(ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE,
                    PracticalErrorCode.PRACTICAL_ASSESSMENT_DISABLED, failure.getMessage()));
        }
        return Optional.empty();
    }

    /**
     * Gives the 403 answer of a caller that may not read evidence.
     * @param failure the access error
     * @return the problem+json response
     */
    static ResponseEntity<ErrorApi> accessDenied(AssessmentAccessDeniedException failure) {
        return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, failure.getMessage());
    }
}
