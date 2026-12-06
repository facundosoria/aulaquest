package ar.edu.utn.frc.tup.p4.dashboards.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Answers 400 when the integrity summary gets an invalid cursor or limit, as its documentation says, instead of
 * letting the {@link IllegalArgumentException} of the service reach the global handler as a server error.
 */
@RestControllerAdvice(assignableTypes = CourseIntegritySummaryController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseDashboardExceptionHandler {

    /**
     * Translates an invalid page request.
     * @param exception the rejection, whose message names the invalid parameter
     * @return the Problem Details response
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorApi> invalidPage(IllegalArgumentException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR, exception.getMessage());
    }
}
