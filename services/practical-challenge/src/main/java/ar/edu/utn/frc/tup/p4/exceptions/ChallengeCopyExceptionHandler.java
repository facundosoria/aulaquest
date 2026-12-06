package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates a refused practical challenge copy into the shared
 * {@code application/problem+json} body with its stable code.
 */
@RestControllerAdvice
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class ChallengeCopyExceptionHandler {

    /**
     * Answers a refused copy with the status and code its cause chose.
     * @param exception the refusal
     * @return the problem answer
     */
    @ExceptionHandler(ChallengeCopyException.class)
    public ResponseEntity<ErrorApi> challengeCopy(ChallengeCopyException exception) {
        return ProblemResponses.coded(exception.getStatus(), exception.getCode(), exception.getMessage());
    }
}
