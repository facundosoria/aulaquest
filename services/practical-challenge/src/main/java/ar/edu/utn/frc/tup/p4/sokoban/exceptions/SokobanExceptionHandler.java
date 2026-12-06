package ar.edu.utn.frc.tup.p4.sokoban.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.sokoban.controllers.SokobanAuthoringController;
import ar.edu.utn.frc.tup.p4.sokoban.controllers.SokobanGameController;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates the Sokoban failures to the same Problem Details envelope used by the rest of the service.
 * It only advises the Sokoban controllers, so no existing handler is affected.
 */
@RestControllerAdvice(assignableTypes = {SokobanAuthoringController.class, SokobanGameController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SokobanExceptionHandler {

    /**
     * Maps a Sokoban business failure.
     * @param exception the failure
     * @return the Problem Details response
     */
    @ExceptionHandler(SokobanException.class)
    ResponseEntity<ErrorApi> sokoban(SokobanException exception) {
        SokobanError error = exception.getError();
        return ProblemResponses.problem(error.status(), error.slug(), exception.getMessage());
    }

    /**
     * Reports a challenge the caller may not see as not found, and one the caller may only view as forbidden to edit.
     * @param exception the access refusal
     * @return the Problem Details response
     */
    @ExceptionHandler(PracticalChallengeNotFoundException.class)
    ResponseEntity<ErrorApi> challengeNotFound(PracticalChallengeNotFoundException exception) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND,
                exception.getMessage());
    }

    /**
     * Reports a caller who may see the challenge but not edit it.
     * @param exception the access refusal
     * @return the Problem Details response
     */
    @ExceptionHandler(PracticalChallengeEditForbiddenException.class)
    ResponseEntity<ErrorApi> challengeEditForbidden(PracticalChallengeEditForbiddenException exception) {
        return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN,
                exception.getMessage());
    }

    /**
     * Maps an unreadable body (invalid JSON or a value of the wrong type).
     * @return the Problem Details response
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorApi> unreadable() {
        return ProblemResponses.problem(HttpStatus.BAD_REQUEST, "malformed-request-body",
                "The body contains an invalid value");
    }
}
