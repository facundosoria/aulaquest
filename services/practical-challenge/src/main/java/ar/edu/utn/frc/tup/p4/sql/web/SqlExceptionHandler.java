package ar.edu.utn.frc.tup.p4.sql.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.inline.web.InlineAttemptController;
import ar.edu.utn.frc.tup.p4.sql.application.SqlRateLimitedException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;

import lombok.NoArgsConstructor;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Answers of the SQL challenges that are not errors of the request: too many
 * trial runs (429) and no capacity to run scripts right now (503). The
 * submission of an SQL attempt goes through the inline controller, so it is
 * covered as well.
 */
@RestControllerAdvice(assignableTypes = {SqlAttemptController.class, SqlAssessmentController.class,
        ar.edu.utn.frc.tup.p4.assessment.session.web.AttemptSubmitController.class,
        InlineAttemptController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SqlExceptionHandler {

    /**
     * Translates a student that runs too often into a 429 with the wait to retry.
     * @param exception the rate limit error
     * @return the Problem Details response with a Retry-After header
     */
    @ExceptionHandler(SqlRateLimitedException.class)
    ResponseEntity<ErrorApi> rateLimited(SqlRateLimitedException exception) {
        ErrorApi body = ProblemResponses.body(HttpStatus.TOO_MANY_REQUESTS, PracticalErrorCode.RATE_LIMITED,
                "sql-rate-limited", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(), exception.getMessage(),
                Map.of(), List.of());
        body.setRetryAfterSeconds(exception.getRetryAfterSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(body);
    }

    /**
     * Translates a service without capacity into a 503. Nothing was stored, so the caller can retry.
     * @param exception the capacity error
     * @return the Problem Details response
     */
    @ExceptionHandler(SqlUnavailableException.class)
    ResponseEntity<ErrorApi> unavailable(SqlUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, "5")
                .body(ProblemResponses.body(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                        "sql-busy", HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), exception.getMessage(),
                        Map.of(), List.of()));
    }
}
