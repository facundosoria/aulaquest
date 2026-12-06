package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.controllers.ReferenceSolutionController;
import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;
import lombok.NoArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.util.List;
import java.util.Map;

/** Content-free failures scoped to private reference authoring. */
@RestControllerAdvice(assignableTypes = ReferenceSolutionController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
public class ReferenceSolutionExceptionHandler {
    /**
     * Maps a safe authoring rejection.
     * @param failure classified error without private content
     * @return safe problem response
     */
    @ExceptionHandler(ReferenceSolutionException.class)
    public ResponseEntity<ErrorApi> rejected(ReferenceSolutionException failure) {
        return problem(failure.getStatus(), codeOf(failure.getStatus()), failure.getMessage());
    }

    /**
     * Reports a challenge the caller may not see as not found, and one the
     * caller may only view as forbidden to edit.
     * @param exception the access refusal
     * @return the Problem Details response
     */
    @ExceptionHandler(PracticalChallengeNotFoundException.class)
    ResponseEntity<ErrorApi> challengeNotFound(PracticalChallengeNotFoundException exception) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND,
                exception.getMessage());
    }

    /**
     * Reports a caller who may see the challenge but not edit it.
     * @param exception the access refusal
     * @return the Problem Details response
     */
    @ExceptionHandler(PracticalChallengeEditForbiddenException.class)
    ResponseEntity<ErrorApi> challengeEditForbidden(PracticalChallengeEditForbiddenException exception) {
        return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN,
                exception.getMessage());
    }

    /**
     * Avoids exposing the JSON parser's rejected content.
     * @return safe bad request
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorApi> malformed() {
        return problem(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST,
                "The reference request contains an invalid value");
    }

    /**
     * Avoids exposing SQL parameters when persistence fails.
     * @return safe temporary unavailability
     */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorApi> persistenceUnavailable() {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.PRACTICAL_REFERENCE_STORAGE_UNAVAILABLE,
                "Private reference storage is temporarily unavailable");
    }

    /**
     * Answers the 409 problem the challenge endpoints answer while the template
     * repository of the challenge is still being created (or its creation
     * failed), so a confirmation that needs the reviewed version gets the
     * advertised provisioning refusal instead of a generic 500.
     * @param exception the provisioning refusal
     * @return the shared conflict response, verbatim
     */
    @ExceptionHandler(ChallengeProvisioningException.class)
    public ResponseEntity<ErrorApi> challengeProvisioning(ChallengeProvisioningException exception) {
        return WorkspaceExceptionMappings.challengeProvisioningResponse(exception);
    }

    /**
     * Reports Courses being unavailable while resolving the caller's teaching
     * membership, mirroring the 503 of the challenge endpoints.
     * @param exception the unavailable dependency
     * @return the Problem Details response
     */
    @ExceptionHandler(TeachingMembershipUnavailableException.class)
    public ResponseEntity<ErrorApi> teachingMembershipUnavailable(TeachingMembershipUnavailableException exception) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "Teaching membership is temporarily unavailable");
    }

    private static PracticalErrorCode codeOf(HttpStatus status) {
        return switch (status) {
            case CONFLICT -> PracticalErrorCode.PRACTICAL_REFERENCE_SOLUTION_CONFLICT;
            case NOT_FOUND -> PracticalErrorCode.PRACTICAL_REFERENCE_SOLUTION_CHALLENGE_NOT_FOUND;
            case FORBIDDEN -> PracticalErrorCode.PRACTICAL_REFERENCE_SOLUTION_FORBIDDEN;
            default -> PracticalErrorCode.PRACTICAL_REFERENCE_SOLUTION_CONTENT_INVALID;
        };
    }

    private ResponseEntity<ErrorApi> problem(HttpStatus status, PracticalErrorCode code, String detail) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ProblemResponses.body(status, code, "reference-solution-" + status.value(),
                        status.getReasonPhrase(), detail, Map.of(), List.of()));
    }
}
