package ar.edu.utn.frc.tup.p4.assessment.regrade.web;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Answers the teacher re-correction controller. It extends the workspace mappings because the copy
 * reads the frozen submission, so a missing submission answers as it does on the submission endpoints.
 */
@RestControllerAdvice(assignableTypes = AttemptRegradeController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptRegradeExceptionHandler extends WorkspaceExceptionMappings {

    /**
     * Answers a request that breaks a rule, listing every rejected field in snake_case.
     * @param exception the rejected fields
     * @return the 400 problem with {@code errors[]}
     */
    @ExceptionHandler(RegradeValidationException.class)
    ResponseEntity<ErrorApi> invalid(RegradeValidationException exception) {
        var errors = exception.issues().stream()
                .map(issue -> ErrorFieldApi.builder().field(issue.field()).code(issue.code().code())
                        .params(issue.params()).build())
                .toList();
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "regrade-invalid", HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The re-correction request is not valid", Map.of(), errors);
    }

    /**
     * Answers a re-correction that is not part of the attempt with 404.
     * @param exception the missing re-correction
     * @return the 404 problem
     */
    @ExceptionHandler(RegradeNotFoundException.class)
    ResponseEntity<ErrorApi> notFound(RegradeNotFoundException exception) {
        return ProblemResponses.problem(HttpStatus.NOT_FOUND, "regrade-not-found",
                "The re-correction does not belong to this attempt.");
    }

    /**
     * Answers an operation that the current state of the attempt or the review does not allow.
     * @param exception the conflict
     * @return the 409 problem
     */
    @ExceptionHandler(RegradeConflictException.class)
    ResponseEntity<ErrorApi> conflict(RegradeConflictException exception) {
        return ProblemResponses.problem(HttpStatus.CONFLICT, "regrade-conflict", exception.getMessage());
    }

    /**
     * Answers a deployment or input that cannot serve the re-correction right now.
     * @param exception the unavailability
     * @return the 503 problem
     */
    @ExceptionHandler(RegradeUnavailableException.class)
    ResponseEntity<ErrorApi> unavailable(RegradeUnavailableException exception) {
        return ProblemResponses.problem(HttpStatus.SERVICE_UNAVAILABLE, "regrade-unavailable",
                exception.getMessage());
    }

    /** Answers when the pinned bug-fixing baseline is no longer usable.
     * @param exception the unavailable baseline
     * @return the conflict response
     */
    @ExceptionHandler(BugFixBaselineException.class)
    ResponseEntity<ErrorApi> bugFixBaseline(BugFixBaselineException exception) {
        return ProblemResponses.coded(exception.getStatus(), exception.getCode(), exception.getCode().legacySlug(),
                exception.getMessage(), Map.of());
    }

    /** Answers when the pinned refactoring baseline is no longer usable.
     * @param exception the unavailable baseline
     * @return the conflict response
     */
    @ExceptionHandler(RefactoringBaselineException.class)
    ResponseEntity<ErrorApi> refactoringBaseline(RefactoringBaselineException exception) {
        return ProblemResponses.coded(exception.getStatus(), exception.getCode(), exception.getCode().legacySlug(),
                exception.getMessage(), Map.of());
    }
}
