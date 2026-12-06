package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAuthorizationNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBaseUrlNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitChallengeIdRequiredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCommandNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitDeviceLabelInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeRateLimitedException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Problem+json answers of the teacher Git credential API. The exchange refusal
 * is deliberately generic: an unknown, expired or already consumed bootstrap
 * gets the same answer, so the state of the proof is never leaked. No handler
 * ever includes the bearer, its hash or the request body in the answer.
 */
@RestControllerAdvice(assignableTypes = {TeacherGitAuthorizationController.class,
        TeacherGitBootstrapExchangeController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitCredentialExceptionHandler {

    /**
     * Translates an unusable bootstrap into the single generic 401.
     * @param exception the exception thrown
     * @return the generic problem
     */
    @ExceptionHandler(TeacherGitBootstrapInvalidException.class)
    public ResponseEntity<ErrorApi> bootstrapInvalid(TeacherGitBootstrapInvalidException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.UNAUTHORIZED, PracticalErrorCode.UNAUTHENTICATED,
                "teacher-git-bootstrap-invalid", "Bootstrap rejected", exception.getMessage(), Map.of(),
                List.of()));
    }

    /**
     * Translates a text/plain exchange that omitted the challenge binding into a 400.
     * @param exception the exception thrown
     * @return the bad-request problem
     */
    @ExceptionHandler(TeacherGitChallengeIdRequiredException.class)
    public ResponseEntity<ErrorApi> challengeIdRequired(TeacherGitChallengeIdRequiredException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "teacher-git-challenge-id-required", "Challenge id required", exception.getMessage(), Map.of(),
                List.of()));
    }

    /**
     * Translates an authorization that does not belong to the challenge and
     * professor into a 404.
     * @param exception the exception thrown
     * @return the not-found problem
     */
    @ExceptionHandler(TeacherGitAuthorizationNotFoundException.class)
    public ResponseEntity<ErrorApi> authorizationNotFound(TeacherGitAuthorizationNotFoundException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND,
                "teacher-git-authorization-not-found", "Authorization not found", exception.getMessage(),
                Map.of(), List.of()));
    }

    /**
     * Translates an exceeded exchange attempt limit into a 429 with Retry-After.
     * @param exception the exception thrown
     * @return the rate-limited problem
     */
    @ExceptionHandler(TeacherGitExchangeRateLimitedException.class)
    public ResponseEntity<ErrorApi> exchangeRateLimited(TeacherGitExchangeRateLimitedException exception) {
        ErrorApi body = ProblemResponses.body(HttpStatus.TOO_MANY_REQUESTS, PracticalErrorCode.RATE_LIMITED,
                "teacher-git-exchange-rate-limited", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                exception.getMessage(), Map.of("retryAfterSeconds", exception.getRetryAfterSeconds()), List.of());
        body.setRetryAfterSeconds(exception.getRetryAfterSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(body);
    }

    /**
     * Translates an unusable creation member, such as a foreign group, an
     * explicit-null access mode or an invalid expiration union, into a 400.
     * @param exception the exception thrown
     * @return the bad-request problem
     */
    @ExceptionHandler(TeacherGitProfileValidationException.class)
    public ResponseEntity<ErrorApi> creationValidation(TeacherGitProfileValidationException exception) {
        List<ErrorFieldApi> errors = exception.getField() == null ? List.of()
                : List.of(ErrorFieldApi.builder().field(exception.getField())
                        .code(PracticalErrorCode.VALIDATION_INVALID_VALUE.code()).params(Map.of()).build());
        return noStore(ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "validation-error", HttpStatus.BAD_REQUEST.getReasonPhrase(), exception.getMessage(), Map.of(),
                errors));
    }

    /**
     * Translates an invalid device label into a 400.
     * @param exception the exception thrown
     * @return the bad-request problem
     */
    @ExceptionHandler(TeacherGitDeviceLabelInvalidException.class)
    public ResponseEntity<ErrorApi> deviceLabelInvalid(TeacherGitDeviceLabelInvalidException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "teacher-git-device-label-invalid", "Invalid device label", exception.getMessage(), Map.of(),
                List.of()));
    }

    /**
     * Translates a missing challenge, or one that belongs to another professor,
     * into the shared 404 so existence is hidden.
     * @param exception the exception thrown
     * @return the not-found problem
     */
    @ExceptionHandler(PracticalChallengeNotFoundException.class)
    public ResponseEntity<ErrorApi> challengeNotFound(PracticalChallengeNotFoundException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND,
                exception.getMessage()));
    }

    /**
     * Translates a caller who may see a challenge but not edit it into a 403, so a
     * read-only teacher cannot issue or revoke a Git credential for it.
     * @param exception the exception thrown
     * @return the edit refusal
     */
    @ExceptionHandler(PracticalChallengeEditForbiddenException.class)
    public ResponseEntity<ErrorApi> challengeEditForbidden(PracticalChallengeEditForbiddenException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.FORBIDDEN,
                PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN, exception.getMessage()));
    }

    /**
     * Translates a missing or unsafe canonical external origin into a 503. The
     * creation is refused before persisting a bootstrap.
     * @param exception the exception thrown
     * @return the unavailable problem
     */
    @ExceptionHandler(TeacherGitBaseUrlNotConfiguredException.class)
    public ResponseEntity<ErrorApi> baseUrlNotConfigured(TeacherGitBaseUrlNotConfiguredException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "teacher-git-base-url-not-configured", "Teacher Git base URL not configured",
                exception.getMessage(), Map.of(), List.of()));
    }

    /**
     * Translates a missing command renderer into a 503. The creation is refused
     * before persisting a bootstrap.
     * @param exception the exception thrown
     * @return the unavailable problem
     */
    @ExceptionHandler(TeacherGitCommandNotConfiguredException.class)
    public ResponseEntity<ErrorApi> commandNotConfigured(TeacherGitCommandNotConfiguredException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "teacher-git-command-not-configured", "Teacher Git command not configured",
                exception.getMessage(), Map.of(), List.of()));
    }

    /**
     * Translates a challenge whose template repository is not ready into the
     * shared retryable 409.
     * @param exception the exception thrown
     * @return the provisioning problem
     */
    @ExceptionHandler(ChallengeProvisioningException.class)
    public ResponseEntity<ErrorApi> challengeProvisioning(ChallengeProvisioningException exception) {
        return noStore(WorkspaceExceptionMappings.challengeProvisioningResponse(exception));
    }

    private static ResponseEntity<ErrorApi> noStore(ResponseEntity<ErrorApi> response) {
        return ResponseEntity.status(response.getStatusCode())
                .headers(response.getHeaders())
                .cacheControl(CacheControl.noStore())
                .body(response.getBody());
    }
}
