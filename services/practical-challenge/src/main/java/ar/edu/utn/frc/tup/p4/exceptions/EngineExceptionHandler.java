package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.controllers.AttemptCorrectionController;
import ar.edu.utn.frc.tup.p4.controllers.EngineController;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * Exception handler of the engine endpoints (evaluation and correction read). It
 * translates their exceptions and Spring validation errors into the common
 * {@link ErrorApi} {@code application/problem+json} format (RFC 9457). A student
 * who is not the owner gets the same not found an unknown attempt gets; a
 * professor who is not an assigned teacher of the attempt's course gets
 * {@code access-denied}.
 */
@RestControllerAdvice(assignableTypes = {EngineController.class, AttemptCorrectionController.class,
        ar.edu.utn.frc.tup.p4.dashboards.web.CourseAttemptSummaryController.class,
        ar.edu.utn.frc.tup.p4.dashboards.web.CourseIntegritySummaryController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
public class EngineExceptionHandler {

    /**
     * Invalid pinned rubric or mismatched evaluation language.
     * @param exception the rubric rejection
     * @return the Problem Details response for the rejection
     */
    @ExceptionHandler(InvalidEvaluationRubricException.class)
    ResponseEntity<ErrorApi> invalidRubric(InvalidEvaluationRubricException exception) {
        return build(HttpStatus.BAD_REQUEST, exception.code(), exception.getMessage());
    }

    /**
     * Translates {@code @Valid} validation errors into a 400 response.
     * @param exception the validation exception thrown by Spring
     * @return the response with the detail of the invalid fields
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorApi> validationError(MethodArgumentNotValidException exception) {
        String fieldErrors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .distinct()
                .collect(Collectors.joining("; "));
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "validation-error", HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The submitted data is not valid. " + fieldErrors, Map.of(),
                ValidationErrors.fields(exception.getBindingResult().getFieldErrors()));
    }

    /**
     * Translates an unreadable request body into a 400 response.
     * @return the response indicating that the body is invalid
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorApi> unreadableRequest() {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST, "The body contains an invalid value");
    }

    /**
     * Translates {@link InvalidEvaluationRequestException} into a 400 response.
     * @param exception the exception thrown
     * @return the response with the reason the request is invalid
     */
    @ExceptionHandler(InvalidEvaluationRequestException.class)
    ResponseEntity<ErrorApi> invalidRequest(InvalidEvaluationRequestException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_EVALUATION_REQUEST_INVALID,
                PracticalErrorCode.PRACTICAL_EVALUATION_REQUEST_INVALID.legacySlug(), exception.getMessage(),
                exception.getParams());
    }

    /**
     * Translates {@link EngineInputNotFoundException} into a 404 response.
     * @param exception the exception thrown
     * @return the response with what was not found
     */
    @ExceptionHandler(EngineInputNotFoundException.class)
    ResponseEntity<ErrorApi> notFound(EngineInputNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ENGINE_INPUT_NOT_FOUND, exception.getMessage());
    }

    /** Translates an unavailable pinned bug-fixing baseline into its conflict response.
     * @param exception the unavailable baseline
     * @return the Problem Details response
     */
    @ExceptionHandler(BugFixBaselineException.class)
    ResponseEntity<ErrorApi> bugFixBaseline(BugFixBaselineException exception) {
        return ProblemResponses.coded(exception.getStatus(), exception.getCode(), exception.getCode().legacySlug(),
                exception.getMessage(), exception.getParams());
    }

    /**
     * Translates an unavailable pinned refactoring baseline into its coded response.
     * @param exception the unavailable baseline
     * @return the Problem Details response
     */
    @ExceptionHandler(RefactoringBaselineException.class)
    ResponseEntity<ErrorApi> refactoringBaseline(RefactoringBaselineException exception) {
        return build(exception.getStatus(), exception.getCode(), exception.getMessage());
    }

    /**
     * Translates {@link AttemptNotFoundException} into a 404 response.
     * @param exception the exception thrown
     * @return the response with the attempt not found message
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    ResponseEntity<ErrorApi> attemptNotFound(AttemptNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, exception.getMessage());
    }

    /**
     * Translates {@link CorrectionNotFoundException} into a 404 response.
     * @param exception the exception thrown
     * @return the response with the correction not found message
     */
    @ExceptionHandler(CorrectionNotFoundException.class)
    ResponseEntity<ErrorApi> correctionNotFound(CorrectionNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CORRECTION_NOT_FOUND, exception.getMessage());
    }

    /**
     * Translates {@link CorrectionNotRequeueableException} into a 409 response.
     * @param exception the exception thrown
     * @return the response with the state that made the request impossible
     */
    @ExceptionHandler(CorrectionNotRequeueableException.class)
    ResponseEntity<ErrorApi> correctionNotRequeueable(CorrectionNotRequeueableException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_CORRECTION_NOT_REQUEUEABLE,
                exception.getMessage());
    }

    /**
     * Answers 409 for a correction that already has a Sandbox run.
     * That run is final and is never executed again.
     * @param exception the exception thrown
     * @return the response with the run id as a parameter
     */
    @ExceptionHandler(CorrectionHasSandboxRunException.class)
    ResponseEntity<ErrorApi> correctionHasSandboxRun(CorrectionHasSandboxRunException exception) {
        PracticalErrorCode code = PracticalErrorCode.PRACTICAL_CORRECTION_NOT_REQUEUEABLE_RUN_FAILED;
        return ProblemResponses.coded(HttpStatus.CONFLICT, code, code.legacySlug(), exception.getMessage(),
                exception.params());
    }

    /**
     * Translates {@link AssessmentAccessDeniedException} into a 403 response.
     * It carries the single public message, so attempt ids cannot be probed.
     * @param exception the exception thrown
     * @return the access denied response
     */
    @ExceptionHandler(AssessmentAccessDeniedException.class)
    ResponseEntity<ErrorApi> accessDenied(AssessmentAccessDeniedException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, exception.getMessage());
    }

    /**
     * Translates an unreachable course source into a retryable 503: the teaching
     * assignment could not be confirmed, so the read is not denied and the caller
     * can ask again later.
     * @param exception the exception thrown
     * @return the response with the single public message
     */
    @ExceptionHandler(TeachingMembershipUnavailableException.class)
    ResponseEntity<ErrorApi> teachingMembershipUnavailable(TeachingMembershipUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "teaching-membership-unavailable", exception.getMessage(), Map.of("dependency", "courses"));
    }

    /**
     * Answers 409 when the attempt has no frozen submission to grade yet:
     * the student has to deliver first.
     * @param exception the exception thrown
     * @return the response with the conflict
     */
    @ExceptionHandler(RepositoryConflictException.class)
    ResponseEntity<ErrorApi> noFrozenSubmission(RepositoryConflictException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT, exception.getMessage());
    }

    /**
     * Answers a retryable 503 when the Git provider fails while the
     * delivered commit is read.
     * @param exception the exception thrown
     * @return the response naming the Git provider as the failing dependency
     */
    @ExceptionHandler(ProviderTransientException.class)
    ResponseEntity<ErrorApi> providerUnavailable(ProviderTransientException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "provider-unavailable", exception.getMessage(), Map.of("dependency", "git-provider"));
    }

    /**
     * Answers 503 when the course has no usable Git workspace configuration.
     * @param exception the exception thrown
     * @return the response with the missing configuration
     */
    @ExceptionHandler(WorkspaceNotConfiguredException.class)
    ResponseEntity<ErrorApi> workspaceNotConfigured(WorkspaceNotConfiguredException exception) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED,
                exception.getMessage());
    }

    /**
     * Answers 502 when the Git provider permanently rejects the read of the
     * delivered commit, without returning the provider's detail.
     * @param exception the provider rejection, whose detail is not returned
     * @return the response naming the Git provider as the rejecting dependency
     */
    @ExceptionHandler(ProviderClientException.class)
    ResponseEntity<ErrorApi> providerRejected(ProviderClientException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_GATEWAY, PracticalErrorCode.BAD_GATEWAY, "provider-rejected",
                "The provider rejected the delivered submission read", Map.of("dependency", "git-provider"));
    }

    /**
     * Answers 413 when the delivered commit exceeds the review limits. The
     * limit is permanent for that commit, so no retry is suggested.
     * @param exception the exceeded budget
     * @return the payload-too-large response
     */
    @ExceptionHandler(SubmissionReviewTooLargeException.class)
    ResponseEntity<ErrorApi> submissionTooLarge(SubmissionReviewTooLargeException exception) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, PracticalErrorCode.PRACTICAL_SUBMISSION_TOO_LARGE,
                exception.getMessage());
    }

    private ResponseEntity<ErrorApi> build(HttpStatus status, PracticalErrorCode code, String message) {
        return ProblemResponses.coded(status, code, message);
    }
}
