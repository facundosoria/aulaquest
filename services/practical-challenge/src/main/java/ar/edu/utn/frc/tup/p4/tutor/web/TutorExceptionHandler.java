package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDisabledException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorMaterialsUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorSessionNotInitializedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServerException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorResultUncertainException;

import lombok.NoArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Error mappings of the tutor message API.
 */
@RestControllerAdvice(assignableTypes = {TutorMessageController.class, AssessmentTutorController.class})
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TutorExceptionHandler extends WorkspaceExceptionMappings {

    /** Fixed detail of a rejected argument; the real reason is only logged. */
    private static final String INVALID_REQUEST = "The request is not valid";

    /** Logger of the rejected arguments, whose message is never shown. */
    private static final Logger LOG = LoggerFactory.getLogger(TutorExceptionHandler.class);

    /**
     * Keeps an uncertain remote result distinct from a terminal unavailable reply.
     * @param exception the uncertain result
     * @return safe recovery instructions
     */
    @ExceptionHandler(TutorResultUncertainException.class)
    ResponseEntity<ErrorApi> uncertainResult(TutorResultUncertainException exception) {
        return ProblemResponses.coded(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_TUTOR_RESULT_UNCERTAIN,
                "The tutor result is uncertain. Retry the same question with the same client request id.");
    }

    /**
     * Maps an unknown attempt to 404.
     * @param exception the missing attempt error
     * @return the public error response
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    ResponseEntity<ErrorApi> attemptNotFound(AttemptNotFoundException exception) {
        return untyped(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND,
                exception.getMessage());
    }

    /**
     * Maps an attempt whose immutable permission denies the tutor to 403 with
     * the stable machine-readable code, before any provider call.
     * @param exception the denied interaction
     * @return the public error response
     */
    @ExceptionHandler(TutorDisabledException.class)
    ResponseEntity<ErrorApi> tutorDisabled(TutorDisabledException exception) {
        return untyped(HttpStatus.FORBIDDEN, PracticalErrorCode.TUTOR_DISABLED,
                "The AI tutor is not enabled for this attempt");
    }

    /**
     * Maps a closed attempt or a missing tutor session to 409.
     * @param exception the rejected interaction
     * @return the public error response
     */
    @ExceptionHandler({TutorInteractionNotAllowedException.class, TutorSessionNotInitializedException.class})
    ResponseEntity<ErrorApi> interactionConflict(RuntimeException exception) {
        PracticalErrorCode code = exception instanceof TutorInteractionNotAllowedException
                ? PracticalErrorCode.PRACTICAL_TUTOR_INTERACTION_NOT_ALLOWED
                : PracticalErrorCode.PRACTICAL_TUTOR_SESSION_NOT_INITIALIZED;
        return untyped(HttpStatus.CONFLICT, code, exception.getMessage());
    }

    /**
     * Maps an exhausted tutor allowance to 429 without blocking the attempt.
     * @param exception the provider usage-limit signal
     * @return the public error response
     */
    @ExceptionHandler(TutorUsageLimitReachedException.class)
    ResponseEntity<ErrorApi> usageLimitReached(TutorUsageLimitReachedException exception) {
        String retryAfter = exception.retryAfter();
        ResponseEntity<ErrorApi> problem = ProblemResponses.coded(HttpStatus.TOO_MANY_REQUESTS,
                PracticalErrorCode.PRACTICAL_TUTOR_USAGE_LIMIT_REACHED, null, exception.getMessage(),
                retryParams(retryAfter));
        return retryAfter == null ? problem : ResponseEntity.status(problem.getStatusCode())
                .headers(problem.getHeaders()).header("Retry-After", retryAfter).body(problem.getBody());
    }

    /**
     * Maps an unusable material selection to a controlled 422 the learner can correct.
     * @param exception the rejected selection
     * @return the public error response
     */
    @ExceptionHandler(TutorDocumentSelectionInvalidException.class)
    ResponseEntity<ErrorApi> documentSelectionInvalid(TutorDocumentSelectionInvalidException exception) {
        return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY,
                PracticalErrorCode.PRACTICAL_TUTOR_DOCUMENT_SELECTION_INVALID,
                "The selected material is not available. Pick other material or send the message without a selection.");
    }

    /**
     * Maps a material listing the provider refused or could not serve to 404, 403 or 503,
     * without echoing any provider detail.
     * @param exception the classified provider answer
     * @return the public error response
     */
    @ExceptionHandler(TutorMaterialsUnavailableException.class)
    ResponseEntity<ErrorApi> materialsUnavailable(TutorMaterialsUnavailableException exception) {
        return switch (exception.getReason()) {
            case NOT_FOUND -> ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND, null,
                    "The tutor material was not found for this attempt");
            case FORBIDDEN -> ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, null,
                    "The tutor material is not available to this learner");
            case UNAVAILABLE -> ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE,
                    PracticalErrorCode.SERVICE_UNAVAILABLE, null,
                    "The tutor material is temporarily unavailable", Map.of("dependency", "tutor"));
        };
    }

    /**
     * Maps a server-owned failure to a stable generic problem without private details.
     * @param exception the server failure
     * @return safe internal-server-error response
     */
    @ExceptionHandler(TutorServerException.class)
    ResponseEntity<ErrorApi> tutorServerError(TutorServerException exception) {
        return ProblemResponses.coded(HttpStatus.INTERNAL_SERVER_ERROR,
                PracticalErrorCode.PRACTICAL_TUTOR_SERVER_ERROR,
                "The tutor could not respond due to a server error. Please try again later.");
    }

    /**
     * Maps an unavailable or invalid tutor provider to 502.
     * @param exception the provider failure
     * @return the public error response
     */
    @ExceptionHandler({TutorProviderContractException.class, TutorServiceUnavailableException.class})
    ResponseEntity<ErrorApi> tutorUnavailable(RuntimeException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_GATEWAY, PracticalErrorCode.BAD_GATEWAY, null,
                "The AI tutor is temporarily unavailable", Map.of("dependency", "tutor"));
    }

    /**
     * Maps invalid JSON to 400.
     * @param exception the unreadable request
     * @return the public error response
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorApi> unreadableRequest(HttpMessageNotReadableException exception) {
        return untyped(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST, "The body contains an invalid value");
    }

    /**
     * Maps invalid arguments and request-id content collisions to 400.
     * @param exception the rejected argument
     * @return the public problem response
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorApi> invalidArgument(IllegalArgumentException exception) {
        LOG.warn("Tutor request rejected as an invalid argument: {}", exception.getMessage());
        return untyped(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST, INVALID_REQUEST);
    }

    /**
     * Builds a tutor error that never carried a type: it keeps none and only gains the code.
     * @param status the HTTP status of the response
     * @param code the stable error code
     * @param message the public message
     * @return the problem+json response
     */
    private ResponseEntity<ErrorApi> untyped(HttpStatus status, PracticalErrorCode code, String message) {
        return ProblemResponses.coded(status, code, null, message);
    }

    private static Map<String, Object> retryParams(String retryAfter) {
        if (retryAfter == null) {
            return Map.of();
        }
        try {
            return Map.of("retryAfterSeconds", Long.parseLong(retryAfter.trim()));
        } catch (NumberFormatException notSeconds) {
            return Map.of();
        }
    }
}
