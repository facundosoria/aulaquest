package ar.edu.utn.frc.tup.p4.assessment.adjustment.web;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentManualGradingException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Answers the grade adjustment controller: rejected fields as {@code errors[]} in snake_case, and
 * the states that do not allow an adjustment as a conflict.
 */
@RestControllerAdvice(assignableTypes = GradeAdjustmentController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentExceptionHandler {

    /**
     * Answers an adjustment that breaks a rule, listing every rejected field.
     * @param exception the rejected fields
     * @return the 400 problem with {@code errors[]}
     */
    @ExceptionHandler(GradeAdjustmentValidationException.class)
    ResponseEntity<ErrorApi> invalid(GradeAdjustmentValidationException exception) {
        var errors = exception.issues().stream()
                .map(issue -> ErrorFieldApi.builder().field(issue.field()).code(issue.code().code())
                        .params(issue.params()).build())
                .toList();
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "grade-adjustment-invalid", HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The grade adjustment is not valid", Map.of(), errors);
    }

    /**
     * Answers an adjustment that the current state of the attempt does not allow.
     * @param exception the conflict
     * @return the 409 problem
     */
    @ExceptionHandler(GradeAdjustmentConflictException.class)
    ResponseEntity<ErrorApi> conflict(GradeAdjustmentConflictException exception) {
        return ProblemResponses.problem(HttpStatus.CONFLICT, "grade-adjustment-conflict", exception.getMessage());
    }

    /**
     * Answers an adjustment on an attempt that the Motor grades by hand. It has its own problem type so that
     * clients can tell it from the other conflicts without reading the message.
     * @param exception the conflict
     * @return the 409 problem of type {@code grade-adjustment-manual-grading}
     */
    @ExceptionHandler(GradeAdjustmentManualGradingException.class)
    ResponseEntity<ErrorApi> manualGrading(GradeAdjustmentManualGradingException exception) {
        return ProblemResponses.problem(HttpStatus.CONFLICT, "grade-adjustment-manual-grading",
                exception.getMessage());
    }

    /**
     * Answers a course service that cannot confirm the state of the course, as a retryable outage
     * and never as an open course.
     * @param exception the outage
     * @return the 503 problem naming the course service
     */
    @ExceptionHandler(CourseCohortUnavailableException.class)
    ResponseEntity<ErrorApi> courseUnavailable(CourseCohortUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "course-unavailable", exception.getMessage(), Map.of("dependency", "courses"));
    }

    /**
     * Answers an adjustment decided on an outdated revision, reporting the current revision so the
     * client can reload and retry.
     * @param exception the stale revision conflict
     * @return the 409 problem with {@code GRADE_ADJUSTMENT_STALE_REVISION}, {@code params.current_revision}
     *         and {@code errors[]} on {@code expected_revision}
     */
    @ExceptionHandler(GradeAdjustmentStaleException.class)
    ResponseEntity<ErrorApi> staleRevision(GradeAdjustmentStaleException exception) {
        Map<String, Object> params = exception.currentRevision() == null
                ? Map.of()
                : Map.of("current_revision", exception.currentRevision());
        List<ErrorFieldApi> errors = List.of(ErrorFieldApi.builder()
                .field("expected_revision")
                .code(PracticalErrorCode.GRADE_ADJUSTMENT_STALE_REVISION.code())
                .params(params)
                .build());
        return ProblemResponses.coded(HttpStatus.CONFLICT, PracticalErrorCode.GRADE_ADJUSTMENT_STALE_REVISION,
                PracticalErrorCode.GRADE_ADJUSTMENT_STALE_REVISION.legacySlug(),
                HttpStatus.CONFLICT.getReasonPhrase(), exception.getMessage(), params, errors);
    }

    /**
     * Answers a criterion or dimension adjustment on an attempt that has no compatible frozen baseline
     * or no applicable entries to rectify.
     * @param exception the unavailable baseline conflict
     * @return the 409 problem with {@code GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE}
     */
    @ExceptionHandler(GradeAdjustmentCriteriaUnavailableException.class)
    ResponseEntity<ErrorApi> criteriaUnavailable(GradeAdjustmentCriteriaUnavailableException exception) {
        String field = exception.field() == null || exception.field().isBlank()
                ? "criteria"
                : exception.field();
        List<ErrorFieldApi> errors = List.of(ErrorFieldApi.builder()
                .field(field)
                .code(PracticalErrorCode.GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE.code())
                .params(Map.of())
                .build());
        return ProblemResponses.coded(HttpStatus.CONFLICT, PracticalErrorCode.GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE,
                PracticalErrorCode.GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE.legacySlug(),
                HttpStatus.CONFLICT.getReasonPhrase(), exception.getMessage(), Map.of(), errors);
    }

    /**
     * Answers a criterion or dimension adjustment when the feature flag is disabled.
     * @param exception the disabled feature exception
     * @return the 503 problem with {@code GRADE_ADJUSTMENT_CRITERIA_DISABLED}
     */
    @ExceptionHandler(GradeAdjustmentCriteriaDisabledException.class)
    ResponseEntity<ErrorApi> criteriaDisabled(GradeAdjustmentCriteriaDisabledException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.GRADE_ADJUSTMENT_CRITERIA_DISABLED,
                PracticalErrorCode.GRADE_ADJUSTMENT_CRITERIA_DISABLED.legacySlug(), exception.getMessage());
    }
}
