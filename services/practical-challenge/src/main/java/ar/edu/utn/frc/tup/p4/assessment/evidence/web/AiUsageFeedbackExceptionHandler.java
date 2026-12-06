package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Makes another user's, nonexistent, and unreadable attempts indistinguishable. */
@RestControllerAdvice(assignableTypes = AiUsageFeedbackController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
public class AiUsageFeedbackExceptionHandler {

    /**
     * Responde el mismo 404 genérico para los tres casos.
     * @param exception intento ajeno o inexistente
     * @return problema genérico de no encontrado
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    public ResponseEntity<ErrorApi> notFound(AttemptNotFoundException exception) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND,
                "No AI-use feedback is available for this attempt");
    }
}
