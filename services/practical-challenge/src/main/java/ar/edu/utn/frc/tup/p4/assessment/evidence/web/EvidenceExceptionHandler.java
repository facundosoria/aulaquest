package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.AttemptEnvironmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceErasureException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewMarkNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.web.GradeAdjustmentController;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewMarkValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.web.CodeReviewController;
import ar.edu.utn.frc.tup.p4.assessment.review.web.MyCodeReviewsController;
import ar.edu.utn.frc.tup.p4.assessment.review.web.MyReviewMarkController;
import ar.edu.utn.frc.tup.p4.assessment.review.web.ReviewMarkController;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.ValidationErrors;

import lombok.NoArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;

/**
 * Error mappings of the evidence API, built on the shared problem+json responses
 * and the CON-600 error slugs.
 */
@RestControllerAdvice(assignableTypes = {EvidenceReadController.class, EvidenceErasureController.class,
        RunObservationController.class, ReviewMarkController.class, MyReviewMarkController.class,
        CodeReviewController.class, GradeAdjustmentController.class, MyCodeReviewsController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class EvidenceExceptionHandler {

    /** Retry hint, in seconds, of a telemetry read that was busy or unavailable. */
    private static final Map<String, Object> RETRY_HINT = Map.of("retryAfterSeconds", 1);

    /** Maps stable safe telemetry errors, without query/database/payload text.
     * @param exception safe classification
     * @return typed problem with controlled retry and cache policy
     */
    @ExceptionHandler(TelemetryQueryException.class)
    ResponseEntity<ErrorApi> telemetryFailure(TelemetryQueryException exception) {
        ResponseEntity<ErrorApi> problem = switch (exception.code()) {
            case INVALID_RANGE -> ProblemResponses.coded(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_TELEMETRY_RANGE_INVALID,
                    "Supply a UTC half-open range of at most 24 hours, with both endpoints.");
            case INVALID_BUCKET -> ProblemResponses.coded(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_TELEMETRY_BUCKET_INVALID,
                    "Use 1,5,10,15,30,60,120,300,600 seconds and at most 500 UTC-grid buckets.");
            case BUDGET_EXCEEDED -> ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.PRACTICAL_TELEMETRY_BUDGET_EXCEEDED,
                    "Reduce the range or resolution; source history may need operator review.");
            case BUSY -> ProblemResponses.coded(HttpStatus.TOO_MANY_REQUESTS, PracticalErrorCode.RATE_LIMITED,
                    "telemetry-busy", "Telemetry read concurrency is exhausted; retry later.", RETRY_HINT);
            case UNAVAILABLE -> ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE,
                    PracticalErrorCode.SERVICE_UNAVAILABLE, "telemetry-unavailable",
                    "Telemetry sources did not complete within their bounded read budget.", RETRY_HINT);
        };
        var builder = ResponseEntity.status(problem.getStatusCode()).headers(problem.getHeaders())
                .header("Cache-Control", "private, no-store");
        if (exception.code() == TelemetryQueryException.Code.BUSY
                || exception.code() == TelemetryQueryException.Code.UNAVAILABLE) {
            builder.header("Retry-After", "1");
        }
        return builder.body(problem.getBody());
    }

    /**
     * Rejects an invalid registration body without echoing supplied values.
     * @param exception the validation failure
     * @return the stable validation problem
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorApi> invalidBody(MethodArgumentNotValidException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "validation-error", HttpStatus.BAD_REQUEST.getReasonPhrase(), "The submitted data is not valid",
                Map.of(), ValidationErrors.fields(exception.getBindingResult().getFieldErrors()));
    }

    /**
     * Rejects an unreadable registration body without echoing it.
     * @param exception the unreadable body failure
     * @return the stable malformed body problem
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorApi> unreadableBody(HttpMessageNotReadableException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST,
                "The body contains an invalid value");
    }

    /**
     * Rejects invalid pagination without exposing supplied values or internal errors.
     * @param exception invalid argument
     * @return safe validation problem
     */
    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorApi> invalidQuery(RuntimeException exception) {
        if (exception instanceof MethodArgumentTypeMismatchException mismatch
                && "bucket_seconds".equals(mismatch.getName())) {
            return telemetryFailure(new TelemetryQueryException(TelemetryQueryException.Code.INVALID_BUCKET));
        }
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_EVIDENCE_QUERY_INVALID,
                "The evidence query contains an invalid cursor or limit");
    }

    /**
     * Maps safe erasure failures without echoing input or database exception messages.
     * @param exception erasure failure
     * @return stable problem response
     */
    @ExceptionHandler(EvidenceErasureException.class)
    ResponseEntity<ErrorApi> erasureFailure(EvidenceErasureException exception) {
        return switch (exception.code()) {
            case INVALID_REASON -> ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                    "validation-error", HttpStatus.BAD_REQUEST.getReasonPhrase(),
                    "A controlled erasure reason is required; never submit sensitive content.", Map.of(),
                    List.of(ErrorFieldApi.builder().field("reason")
                            .code(PracticalErrorCode.VALIDATION_REQUIRED.code()).build()));
            case ALREADY_ERASED -> ProblemResponses.coded(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_PAYLOAD_ALREADY_ERASED, "The event payload is already erased.");
            case NOT_ERASABLE -> ProblemResponses.coded(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_EVENT_NOT_ERASABLE,
                    "Only CON-008 content-bearing event types may be erased.");
            case CLEARING_FAILED -> ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE,
                    PracticalErrorCode.PRACTICAL_ERASURE_FAILED,
                    "The audit was retained but the payload was not cleared.");
        };
    }

    /**
     * Maps a caller that may not read evidence to 403 (TML-021, DSH-007).
     * @param exception the access error
     * @return the public error response
     */
    @ExceptionHandler(AssessmentAccessDeniedException.class)
    ResponseEntity<ErrorApi> accessDenied(AssessmentAccessDeniedException exception) {
        return EvidenceProblems.accessDenied(exception);
    }

    /**
     * Maps an unreachable course source to a retryable 503 (TML-021): the
     * teaching assignment could not be confirmed, so the read is not denied and
     * the caller can ask again later.
     * @param exception the exception thrown
     * @return the public retryable problem
     */
    @ExceptionHandler(TeachingMembershipUnavailableException.class)
    ResponseEntity<ErrorApi> teachingMembershipUnavailable(TeachingMembershipUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "teaching-membership-unavailable", exception.getMessage(), Map.of("dependency", "courses"));
    }

    /**
     * Maps a missing attempt to 404.
     * @param exception the missing attempt error
     * @return the public error response
     */
    @ExceptionHandler(EvidenceAttemptNotFoundException.class)
    ResponseEntity<ErrorApi> attemptNotFound(EvidenceAttemptNotFoundException exception) {
        return EvidenceProblems.of(exception).orElseThrow();
    }

    /**
     * Maps a mark that breaks a rule the professor can fix to 400.
     * @param exception the validation error
     * @return the public problem
     */
    @ExceptionHandler(ReviewMarkValidationException.class)
    ResponseEntity<ErrorApi> reviewMarkInvalid(ReviewMarkValidationException exception) {
        return ProblemResponses.problem(HttpStatus.BAD_REQUEST, "review-mark-invalid", exception.getMessage());
    }

    /**
     * Maps a mark outside the attempt to 404.
     * @param exception the missing mark error
     * @return the public problem
     */
    @ExceptionHandler(ReviewMarkNotFoundException.class)
    ResponseEntity<ErrorApi> reviewMarkNotFound(ReviewMarkNotFoundException exception) {
        return ProblemResponses.problem(HttpStatus.NOT_FOUND, "review-mark-not-found",
                "The review mark does not belong to this attempt.");
    }

    /**
     * Maps an event that is not part of the attempt to 404 (TML-022).
     * @param exception the missing event error
     * @return the public error response
     */
    @ExceptionHandler(EvidenceEventNotFoundException.class)
    ResponseEntity<ErrorApi> eventNotFound(EvidenceEventNotFoundException exception) {
        return EvidenceProblems.of(exception).orElseThrow();
    }

    /**
     * Maps an attempt whose environment is off to a retryable 503.
     * @param exception the disabled environment error
     * @return the public error response
     */
    @ExceptionHandler(AttemptEnvironmentDisabledException.class)
    ResponseEntity<ErrorApi> environmentDisabled(AttemptEnvironmentDisabledException exception) {
        return EvidenceProblems.of(exception).orElseThrow();
    }
}
