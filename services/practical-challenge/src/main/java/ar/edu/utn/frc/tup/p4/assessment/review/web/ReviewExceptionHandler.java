package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeCommentNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewArchiveNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewArchiveTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewNotAvailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewSessionConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Error mappings of the review package, the review codes and the desktop reviewer routes.
 */
@RestControllerAdvice(assignableTypes = {ReviewPackageController.class, ReviewSessionController.class,
        PublicReviewController.class, ReviewLaunchScriptController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ReviewExceptionHandler extends WorkspaceExceptionMappings {

    /**
     * Answers an attempt that does not exist.
     * @param exception the missing attempt
     * @return the 404 problem
     */
    @ExceptionHandler({AttemptNotFoundException.class, EvidenceAttemptNotFoundException.class})
    ResponseEntity<ErrorApi> attemptNotFound(RuntimeException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, exception.getMessage());
    }

    /**
     * Answers a review code that cannot be exchanged.
     * @param exception the refused code
     * @return the 401 problem
     */
    @ExceptionHandler(ReviewCodeInvalidException.class)
    ResponseEntity<ErrorApi> codeInvalid(ReviewCodeInvalidException exception) {
        return build(HttpStatus.UNAUTHORIZED, "review-code-invalid", exception.getMessage());
    }

    /**
     * Answers a review token that is missing, unknown or expired.
     * @param exception the refused token
     * @return the 401 problem
     */
    @ExceptionHandler(ReviewTokenInvalidException.class)
    ResponseEntity<ErrorApi> tokenInvalid(ReviewTokenInvalidException exception) {
        return build(HttpStatus.UNAUTHORIZED, "review-token-invalid", exception.getMessage());
    }

    /**
     * Answers a delivery that cannot run in the desktop reviewer mode.
     * @param exception the refusal
     * @return the 409 problem
     */
    @ExceptionHandler(ReviewNotAvailableException.class)
    ResponseEntity<ErrorApi> notAvailable(ReviewNotAvailableException exception) {
        return build(HttpStatus.CONFLICT, "review-not-available", exception.getMessage());
    }

    /**
     * Answers a review session operation the current state does not allow.
     * @param exception the conflict
     * @return the 409 problem
     */
    @ExceptionHandler(ReviewSessionConflictException.class)
    ResponseEntity<ErrorApi> sessionConflict(ReviewSessionConflictException exception) {
        return build(HttpStatus.CONFLICT, "review-session-conflict", exception.getMessage());
    }

    /**
     * Answers a frozen submission that does not fit in the reviewer archive.
     * @param exception the refusal
     * @return the 413 problem
     */
    @ExceptionHandler(ReviewArchiveTooLargeException.class)
    ResponseEntity<ErrorApi> archiveTooLarge(ReviewArchiveTooLargeException exception) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, "review-archive-too-large", exception.getMessage());
    }

    /**
     * Answers a review session whose package was never built.
     * @param exception the missing archive
     * @return the 404 problem
     */
    @ExceptionHandler(ReviewArchiveNotFoundException.class)
    ResponseEntity<ErrorApi> archiveNotFound(ReviewArchiveNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, "review-archive-not-found", exception.getMessage());
    }

    /**
     * Answers a comment that breaks a rule, listing every rejected field in snake_case.
     * @param exception the rejected fields
     * @return the 400 problem with {@code errors[]}
     */
    @ExceptionHandler(CodeReviewValidationException.class)
    ResponseEntity<ErrorApi> invalidComment(CodeReviewValidationException exception) {
        var errors = exception.issues().stream()
                .map(issue -> ErrorFieldApi.builder().field(issue.field()).code(issue.code().code())
                        .params(issue.params()).build())
                .toList();
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "code-review-invalid", HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The code review comment is not valid", Map.of(), errors);
    }

    /**
     * Answers a comment that is not in the teacher's draft.
     * @param exception the missing comment
     * @return the 404 problem
     */
    @ExceptionHandler(CodeCommentNotFoundException.class)
    ResponseEntity<ErrorApi> commentNotFound(CodeCommentNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, "code-comment-not-found", exception.getMessage());
    }

    /**
     * Answers a review operation the current round does not allow.
     * @param exception the conflict
     * @return the 409 problem
     */
    @ExceptionHandler(CodeReviewConflictException.class)
    ResponseEntity<ErrorApi> reviewConflict(CodeReviewConflictException exception) {
        return build(HttpStatus.CONFLICT, "code-review-conflict", exception.getMessage());
    }

    /**
     * Answers a source over its exchange limit.
     * @param exception the limit
     * @return the 429 problem with Retry-After
     */
    @ExceptionHandler(SourceRateLimitedException.class)
    ResponseEntity<ErrorApi> rateLimited(SourceRateLimitedException exception) {
        ErrorApi body = ProblemResponses.body(HttpStatus.TOO_MANY_REQUESTS, PracticalErrorCode.RATE_LIMITED,
                "rate-limited", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(), exception.getMessage(),
                Map.of("retryAfterSeconds", exception.getRetryAfterSeconds()), java.util.List.of());
        body.setRetryAfterSeconds(exception.getRetryAfterSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(body);
    }

    /**
     * Answers a contract version this build cannot speak.
     * @param exception the unsupported version
     * @return the 400 problem
     */
    @ExceptionHandler(UnsupportedContractVersionException.class)
    ResponseEntity<ErrorApi> unsupportedContract(UnsupportedContractVersionException exception) {
        return build(HttpStatus.BAD_REQUEST, "unsupported-contract-version", exception.getMessage());
    }

    /**
     * Answers a review code that cannot be hashed because the pepper is missing.
     * @param exception the outage
     * @return the 503 problem
     */
    @ExceptionHandler(PairingPepperNotConfiguredException.class)
    ResponseEntity<ErrorApi> pepperMissing(PairingPepperNotConfiguredException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "assessment-not-configured", exception.getMessage(), Map.of("dependency", "assessment"));
    }

    /**
     * Answers an assessment dependency that is not configured or reachable.
     * @param exception the outage
     * @return the 503 problem
     */
    @ExceptionHandler(AssessmentUnavailableException.class)
    ResponseEntity<ErrorApi> assessmentUnavailable(AssessmentUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "assessment-unavailable", exception.getMessage(), Map.of("dependency", "assessment"));
    }
}
