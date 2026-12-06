package ar.edu.utn.frc.tup.p4.llm.evaluation;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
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

/** Sanitizes invalid stored evaluations without returning their private payloads. */
@RestControllerAdvice(assignableTypes = AiEvaluationController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
public class AiEvaluationExceptionHandler {
    /**
     * Keeps foreign and missing attempts indistinguishable.
     * @param exception missing or foreign attempt
     * @return generic not-found problem
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    public ResponseEntity<ErrorApi> notFound(AttemptNotFoundException exception) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND,
                "No published evaluation is available for this attempt");
    }

    /**
     * Refuses a professor who does not teach the course.
     * @param exception the refusal with the single public message
     * @return forbidden problem
     */
    @ExceptionHandler(AssessmentAccessDeniedException.class)
    public ResponseEntity<ErrorApi> accessDenied(AssessmentAccessDeniedException exception) {
        return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, exception.getMessage());
    }

    /**
     * A malformed stored evaluation is not a student session failure.
     * @param exception stored projection validation failure
     * @return retryable service-unavailable problem
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorApi> unavailable(RuntimeException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.BAD_GATEWAY,
                "The AI-use evaluation is temporarily unavailable. Try again later.");
    }
}
