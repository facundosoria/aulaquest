package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;

import lombok.NoArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Exception handler of the Git workspace web layer. It translates the module
 * exceptions into application/problem+json responses and never includes a
 * token, a private key or a stack trace in the body. The mappings live in
 * {@link WorkspaceExceptionMappings}, shared with the practical challenge web
 * layer, which reaches the same provider through the authoring use cases.
 */
@RestControllerAdvice(assignableTypes = {WorkspaceController.class, TemplateAuthoringController.class,
        GitHubInstallationTokenController.class, ChallengeProvisioningController.class})
@NoArgsConstructor
public class WorkspaceExceptionHandler extends WorkspaceExceptionMappings {

    /**
     * Reports a challenge the caller may not see as not found.
     * @param exception the access refusal
     * @return the Problem Details response
     */
    @ExceptionHandler(PracticalChallengeNotFoundException.class)
    public ResponseEntity<ErrorApi> challengeNotFound(PracticalChallengeNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND, exception.getMessage());
    }

    /**
     * Reports a caller who may see the challenge but not edit it.
     * @param exception the access refusal
     * @return the Problem Details response
     */
    @ExceptionHandler(PracticalChallengeEditForbiddenException.class)
    public ResponseEntity<ErrorApi> challengeEditForbidden(PracticalChallengeEditForbiddenException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN, exception.getMessage());
    }

    /**
     * Translates a missing attempt into a 404. The read-only version history
     * of a workspace reaches an attempt by id, so it answers not found exactly
     * like the attempt query endpoints.
     * @param exception the exception thrown
     * @return the response with the attempt not found message
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    public ResponseEntity<ErrorApi> attemptNotFound(AttemptNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, exception.getMessage());
    }
}
