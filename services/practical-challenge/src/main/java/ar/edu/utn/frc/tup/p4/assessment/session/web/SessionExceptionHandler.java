package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.EnvironmentNotEligibleException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.ConsentRequiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SignatureInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionHeadUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.config.LogThrottle;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Error mappings of the assessment session API, built on the shared
 * problem+json responses and the CON-600 error slugs.
 */
@RestControllerAdvice(assignableTypes = {PairingCodeController.class, DevDeadlineController.class,
        PublicSessionController.class, DevSessionEventsController.class, DevSessionPingController.class,
        SessionTokenRefreshController.class, ConsentController.class, SessionRevokeController.class,
        SessionLogoutController.class, SessionStatusController.class, AttemptSubmitController.class,
        AttemptDeadlineUploadController.class})
@NoArgsConstructor
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class SessionExceptionHandler extends WorkspaceExceptionMappings {

    /** Longest part of an exception message written to the log. */
    private static final int LOGGED_MESSAGE_LIMIT = 300;

    /**
     * Keeps a public endpoint that desktops retry from writing the same warning on every call: each distinct
     * exception class and message is written in full once per window and the repeats go to debug.
     */
    private final LogThrottle notConfiguredLog = new LogThrottle(Duration.ofMinutes(5), 64);

    /**
     * Maps a submitted or expired attempt to 409.
     * @param exception the state error
     * @return the public error response
     */
    @ExceptionHandler(AttemptNotActiveException.class)
    ResponseEntity<ErrorApi> attemptNotActive(AttemptNotActiveException exception) {
        return sessionProblem(exception);
    }

    /**
     * Maps an attempt whose environment is not enabled to 409.
     * @param exception the eligibility error
     * @return the public error response
     */
    @ExceptionHandler(EnvironmentNotEligibleException.class)
    ResponseEntity<ErrorApi> environmentNotEligible(EnvironmentNotEligibleException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_ENVIRONMENT_NOT_ELIGIBLE, exception.getMessage());
    }

    /**
     * Maps an exhausted code allowance to 429 with the Retry-After header and the
     * {@code retry_after_seconds} member.
     * @param exception the limit error
     * @return the public error response with the retry hint
     */
    @ExceptionHandler(PairingCodeRateLimitedException.class)
    ResponseEntity<ErrorApi> codeRateLimited(PairingCodeRateLimitedException exception) {
        return rateLimited(exception.getMessage(), exception.getRetryAfterSeconds());
    }

    /**
     * Maps a source that made too many requests to 429 with the Retry-After header and
     * the {@code retry_after_seconds} member.
     * @param exception the limit error
     * @return the public error response with the retry hint
     */
    @ExceptionHandler(SourceRateLimitedException.class)
    ResponseEntity<ErrorApi> sourceRateLimited(SourceRateLimitedException exception) {
        return rateLimited(exception.getMessage(), exception.getRetryAfterSeconds());
    }

    private ResponseEntity<ErrorApi> rateLimited(String message, long retryAfterSeconds) {
        ErrorApi body = ProblemResponses.body(HttpStatus.TOO_MANY_REQUESTS, PracticalErrorCode.RATE_LIMITED,
                "rate-limited", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(), message,
                Map.of("retryAfterSeconds", retryAfterSeconds), List.of());
        body.setRetryAfterSeconds(retryAfterSeconds);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds))
                .body(body);
    }

    /**
     * Maps a code that cannot be exchanged to 401. Unknown, used, expired and
     * replaced codes are not told apart.
     * @param exception the code error
     * @return the public error response
     */
    @ExceptionHandler(PairingCodeInvalidException.class)
    ResponseEntity<ErrorApi> pairingCodeInvalid(PairingCodeInvalidException exception) {
        return build(HttpStatus.UNAUTHORIZED, PracticalErrorCode.PRACTICAL_PAIRING_CODE_INVALID, exception.getMessage());
    }

    /**
     * Maps a missing pepper, or a rule that has no real implementation yet, to 503:
     * the module cannot issue or check codes safely.
     * @param exception the configuration error
     * @return the public error response
     */
    @ExceptionHandler({PairingPepperNotConfiguredException.class, AssessmentUnavailableException.class})
    ResponseEntity<ErrorApi> notConfigured(RuntimeException exception) {
        logNotConfigured(exception);
        return sessionProblem(exception);
    }

    /**
     * Maps a call made while the assessment environment is disabled to a retryable 503.
     * @param exception the flag error
     * @return the public error response
     */
    @ExceptionHandler(AssessmentDisabledException.class)
    ResponseEntity<ErrorApi> assessmentDisabled(AssessmentDisabledException exception) {
        return sessionProblem(exception);
    }

    /**
     * Maps a submit whose delivery branch has no commit to 409, and one whose tree is
     * beyond the bounds of the Sandbox hand-over to 413. Nothing was frozen in either case.
     * @param exception the submit error
     * @return the public error response
     */
    @ExceptionHandler({SubmissionHeadUnavailableException.class, SubmissionTooLargeException.class})
    ResponseEntity<ErrorApi> submissionRefused(RuntimeException exception) {
        return sessionProblem(exception);
    }

    /**
     * Maps a deadline upload that reserved nothing to 409 with its reason, or to 403 when the named session
     * is no longer the current one of the attempt.
     * @param exception the refusal
     * @return the public error response
     */
    @ExceptionHandler(DeadlineUploadRefusedException.class)
    ResponseEntity<ErrorApi> deadlineUploadRefused(DeadlineUploadRefusedException exception) {
        return sessionProblem(exception);
    }

    /**
     * Maps a session token that is missing, unknown, revoked or expired, or a renewal that is not
     * signed by the device, to 401.
     * @param exception the token error
     * @return the public error response
     */
    @ExceptionHandler({SessionTokenInvalidException.class, SessionRevokedException.class,
            SessionExpiredException.class, SignatureInvalidException.class})
    ResponseEntity<ErrorApi> sessionTokenRefused(RuntimeException exception) {
        return sessionProblem(exception);
    }

    /**
     * Maps a revocation or logout of a session that is already closed to 409.
     * @param exception the state error
     * @return the public error response
     */
    @ExceptionHandler(SessionNotActiveException.class)
    ResponseEntity<ErrorApi> sessionNotActive(SessionNotActiveException exception) {
        return sessionProblem(exception);
    }

    /**
     * Maps an unknown session to 404.
     * @param exception the missing session error
     * @return the public error response
     */
    @ExceptionHandler(SessionNotFoundException.class)
    ResponseEntity<ErrorApi> sessionNotFound(SessionNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_SESSION_NOT_FOUND, exception.getMessage());
    }

    /**
     * Writes why the environment is not configured. The messages of these exceptions name a setting, a stack, a
     * component or a fixed sentence, and already go to the caller in the response; control characters are
     * removed and the length is bounded anyway, so no message can break or flood the log line.
     * @param exception the configuration error
     */
    private void logNotConfigured(RuntimeException exception) {
        String kind = exception.getClass().getSimpleName();
        String message = loggable(exception.getMessage());
        if (notConfiguredLog.allow(kind + ':' + message)) {
            log.warn("Assessment environment not configured ({}): {}", kind, message);
        } else {
            log.debug("Assessment environment still not configured ({}): {}", kind, message);
        }
    }

    private static String loggable(String message) {
        if (message == null) {
            return "";
        }
        String clean = message.replaceAll("\\p{Cntrl}", " ");
        return clean.length() <= LOGGED_MESSAGE_LIMIT ? clean : clean.substring(0, LOGGED_MESSAGE_LIMIT) + "...";
    }

    private static ResponseEntity<ErrorApi> sessionProblem(RuntimeException exception) {
        return SessionProblems.of(exception).orElseThrow();
    }

    /**
     * Maps concurrent requests that kept colliding on a unique value to 409; asking
     * again works.
     * @param exception the conflict error
     * @return the public error response
     */
    @ExceptionHandler(PairingCodeIssueConflictException.class)
    ResponseEntity<ErrorApi> issueConflict(PairingCodeIssueConflictException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_PAIRING_CODE_CONFLICT, exception.getMessage());
    }

    /**
     * Maps an unknown attempt of a dev helper to 404.
     * @param exception the missing attempt error
     * @return the public error response
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    ResponseEntity<ErrorApi> attemptNotFound(AttemptNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, exception.getMessage());
    }

    /**
     * Maps a missing, malformed or unsupported contract version to 400.
     * @param exception the contract error
     * @return the public error response
     */
    @ExceptionHandler(UnsupportedContractVersionException.class)
    ResponseEntity<ErrorApi> unsupportedContractVersion(UnsupportedContractVersionException exception) {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_CONTRACT_VERSION_UNSUPPORTED, exception.getMessage());
    }

    /**
     * Maps an exchange body that is incomplete or has an invalid field to 400.
     * @param exception the validation error
     * @return the public error response
     */
    @ExceptionHandler(InvalidExchangeRequestException.class)
    ResponseEntity<ErrorApi> invalidExchangeRequest(InvalidExchangeRequestException exception) {
        List<ErrorFieldApi> errors = exception.getField() == null ? List.of()
                : List.of(ErrorFieldApi.builder().field(exception.getField()).code(exception.getFieldCode().code())
                        .params(exception.getFieldParams()).build());
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "validation-error", HttpStatus.BAD_REQUEST.getReasonPhrase(), exception.getMessage(), Map.of(),
                errors);
    }

    /**
     * Maps a body that is not readable JSON to 400.
     * @param exception the parsing error
     * @return the public error response
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorApi> malformedBody(HttpMessageNotReadableException exception) {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST, "The request body is not readable");
    }

    /**
     * Maps a missing or unacceptable consent to 422.
     * @param exception the consent error
     * @return the public error response
     */
    @ExceptionHandler(ConsentRequiredException.class)
    ResponseEntity<ErrorApi> consentRequired(ConsentRequiredException exception) {
        Map<String, Object> params = exception.getReason() == null
                ? Map.of() : Map.of("reason", exception.getReason().name().toLowerCase(Locale.ROOT));
        return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_CONSENT_REQUIRED,
                "consent-required", exception.getMessage(), params);
    }
}
