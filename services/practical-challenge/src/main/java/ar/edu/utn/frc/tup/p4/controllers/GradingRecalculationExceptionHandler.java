package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Problem;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Answers the bulk grade recalculation controller: a refused recalculation lists its problems in the
 * {@code problems} parameter, with snake_case keys, and the missing or conflicting states get their own problem types.
 */
@RestControllerAdvice(assignableTypes = GradingRecalculationController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingRecalculationExceptionHandler {

    /** Parameter that lists the problems of a refused recalculation. */
    private static final String PROBLEMS = "problems";

    /**
     * Answers a recalculation that cannot start: a version that is not active, or one that cannot recalculate.
     * @param exception the refusal and its problems
     * @return the 422 problem
     */
    @ExceptionHandler(GradingRecalculationRejectedException.class)
    ResponseEntity<ErrorApi> rejected(GradingRecalculationRejectedException exception) {
        List<Map<String, Object>> problems = exception.problems().stream().map(GradingRecalculationExceptionHandler::view)
                .toList();
        return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_GRADING_RECALCULATION_REJECTED,
                "grading-recalculation-rejected", HttpStatus.UNPROCESSABLE_ENTITY.getReasonPhrase(),
                exception.getMessage(), Map.of(PROBLEMS, problems), List.of());
    }

    /**
     * Answers a recalculation or an attempt outcome that does not exist.
     * @param exception the missing resource
     * @return the 404 problem
     */
    @ExceptionHandler(GradingRecalculationNotFoundException.class)
    ResponseEntity<ErrorApi> notFound(GradingRecalculationNotFoundException exception) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_GRADING_RECALCULATION_NOT_FOUND,
                "grading-recalculation-not-found", exception.getMessage());
    }

    /**
     * Answers a challenge the caller cannot see, the same way as an unknown challenge.
     * @param exception the challenge that is not visible
     * @return the 404 problem
     */
    @ExceptionHandler(PracticalChallengeNotFoundException.class)
    ResponseEntity<ErrorApi> challengeNotFound(PracticalChallengeNotFoundException exception) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND,
                exception.getMessage());
    }

    /**
     * Answers a challenge the caller may view but not edit, as a read-only teacher of its cohort.
     * @param exception the challenge that may not be edited
     * @return the 403 problem
     */
    @ExceptionHandler(PracticalChallengeEditForbiddenException.class)
    ResponseEntity<ErrorApi> challengeEditForbidden(PracticalChallengeEditForbiddenException exception) {
        return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN,
                exception.getMessage());
    }

    /**
     * Answers a decision that does not apply to the state of the outcome.
     * @param exception the conflict
     * @return the 409 problem
     */
    @ExceptionHandler(GradingRecalculationConflictException.class)
    ResponseEntity<ErrorApi> conflict(GradingRecalculationConflictException exception) {
        return ProblemResponses.coded(HttpStatus.CONFLICT, exception.getErrorCode(),
                exception.getErrorCode().legacySlug(), exception.getMessage());
    }

    private static Map<String, Object> view(Problem problem) {
        return Map.of("item_id", problem.itemId() == null ? "" : problem.itemId(), "code", problem.code().name(),
                "message", problem.message());
    }
}
