package ar.edu.utn.frc.tup.p4.assistant.web;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Problem Details (RFC 9457) answers of the assistant endpoint. The {@code code} member is the stable slug the
 * client branches on (contract 06); the {@code type} is the same slug under the shared prefix.
 */
@RestControllerAdvice(assignableTypes = AssistantCompletionsController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class AssistantExceptionHandler {

    /**
     * Maps a failure of the assistant endpoint.
     * @param failure the failure
     * @return the problem response, with Retry-After when the llm service gave one
     */
    @ExceptionHandler(AssistantException.class)
    ResponseEntity<ErrorApi> assistant(AssistantException failure) {
        ResponseEntity<ErrorApi> answer = problem(HttpStatus.valueOf(failure.status()), failure.slug(),
                failure.getMessage(), failure.retryAfter(), failure.reason(), failure.params());
        if (answer.getBody() != null && failure.nextTurnSource() != null) {
            answer.getBody().getParams().put("next_turn_source", failure.nextTurnSource());
        }
        return answer;
    }

    /**
     * Maps a missing Idempotency-Key.
     * @param failure the missing header
     * @return 400 ai-request-invalid
     */
    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<ErrorApi> missingHeader(MissingRequestHeaderException failure) {
        return problem(HttpStatus.BAD_REQUEST, "ai-request-invalid",
                failure.getHeaderName() + " header is required", null, null, Map.of());
    }

    /**
     * Maps an attempt that does not exist.
     * @param failure the missing attempt
     * @return 404
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    ResponseEntity<ErrorApi> attemptNotFound(AttemptNotFoundException failure) {
        return problem(HttpStatus.NOT_FOUND, "attempt-not-found", failure.getMessage(), null, null, Map.of());
    }

    // The problem with its slug as code, Retry-After when given and params.reason when given.
    private static ResponseEntity<ErrorApi> problem(HttpStatus status, String slug, String message,
            String retryAfter, String reason, Map<String, Object> params) {
        ResponseEntity<ErrorApi> base = ProblemResponses.problem(status, slug, message);
        if (base.getBody() != null) {
            base.getBody().setCode(slug);
            base.getBody().getParams().putAll(params);
            if (reason != null) {
                base.getBody().getParams().put("reason", reason);
            }
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status).headers(base.getHeaders());
        if (retryAfter != null) {
            builder.header(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        return builder.body(base.getBody());
    }
}
