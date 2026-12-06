package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeCommentNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewSummaryNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewValidationException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Answers the code review controller. It extends the workspace mappings because the comments
 * read the frozen submission, so a missing submission or an unavailable provider answers as it
 * does on the submission endpoints.
 */
@RestControllerAdvice(assignableTypes = CodeReviewController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CodeReviewExceptionHandler extends WorkspaceExceptionMappings {

    /**
     * Rejects invalid text-only feedback edits without echoing private draft content.
     * @param exception the rejected edit
     * @return problem details
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorApi> invalidFeedbackEdit(IllegalArgumentException exception) {
        return ProblemResponses.problem(HttpStatus.BAD_REQUEST, "grading-feedback-invalid",
                "The grading feedback edit is not valid.");
    }

    /**
     * Answers a comment that breaks a rule, listing every rejected field in snake_case.
     * @param exception the rejected fields
     * @return the 400 problem with {@code errors[]}
     */
    @ExceptionHandler(CodeReviewValidationException.class)
    ResponseEntity<ErrorApi> invalid(CodeReviewValidationException exception) {
        var errors = exception.issues().stream()
                .map(issue -> ErrorFieldApi.builder().field(issue.field()).code(issue.code().code())
                        .params(issue.params()).build())
                .toList();
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "code-review-invalid", HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The code review comment is not valid", Map.of(), errors);
    }

    /**
     * Answers a comment that is not in the caller's own review with 404, so foreign ids are not revealed.
     * @param exception the missing comment
     * @return the 404 problem
     */
    @ExceptionHandler(CodeCommentNotFoundException.class)
    ResponseEntity<ErrorApi> commentNotFound(CodeCommentNotFoundException exception) {
        return ProblemResponses.problem(HttpStatus.NOT_FOUND, "code-comment-not-found",
                "The comment does not belong to you or was not found.");
    }

    /**
     * Answers a summary that does not exist, was deleted, or belongs to another author with 404.
     * @param exception the missing summary
     * @return the 404 problem
     */
    @ExceptionHandler(CodeReviewSummaryNotFoundException.class)
    ResponseEntity<ErrorApi> summaryNotFound(CodeReviewSummaryNotFoundException exception) {
        return ProblemResponses.problem(HttpStatus.NOT_FOUND, "code-review-summary-not-found",
                "The code review summary does not belong to you or was not found.");
    }

    /**
     * Answers an operation that the current state of the review does not allow.
     * @param exception the conflict
     * @return the 409 problem
     */
    @ExceptionHandler(CodeReviewConflictException.class)
    ResponseEntity<ErrorApi> conflict(CodeReviewConflictException exception) {
        return ProblemResponses.problem(HttpStatus.CONFLICT, "code-review-conflict", exception.getMessage());
    }

    /**
     * Answers a course service that cannot say whether the course is closed, as a retryable
     * outage and never as an open course.
     * @param exception the outage
     * @return the 503 problem naming the course service
     */
    @ExceptionHandler(CourseCohortUnavailableException.class)
    ResponseEntity<ErrorApi> courseUnavailable(CourseCohortUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "course-unavailable", exception.getMessage(), Map.of("dependency", "courses"));
    }
}
