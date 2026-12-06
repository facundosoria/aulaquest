package ar.edu.utn.frc.tup.p4.vpcr.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewChallengeController;
import ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewContentStudentController;
import ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewSubmissionController;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Answers the VPCR controllers only. The shared practical-challenge advice
 * keeps the generic mappings; the review-specific validation and the
 * optimistic-lock conflict stay here so they cannot change another modality.
 */
@RestControllerAdvice(assignableTypes = {
        ReviewChallengeController.class,
        ReviewContentStudentController.class,
        ReviewSubmissionController.class
})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class VpcrExceptionHandler {

    /**
     * Maps validation failures in the VPCR contract.
     * @param exception validation failure
     * @return problem response
     */
    @ExceptionHandler(VpcrValidationException.class)
    ResponseEntity<ErrorApi> invalidVpcrRequest(VpcrValidationException exception) {
        List<ErrorFieldApi> fields = exception.getProblems().stream().map(problem -> ErrorFieldApi.builder()
                .index(problem.index()).field(problem.field()).message(problem.message()).build()).toList();
        HttpStatus status = switch (exception.getErrorCode()) {
            case PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED, PRACTICAL_REVIEW_ALREADY_SUBMITTED,
                    PRACTICAL_INLINE_DEADLINE_PASSED -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ProblemResponses.coded(status, exception.getErrorCode(),
                exception.getErrorCode().legacySlug(), status.getReasonPhrase(),
                exception.getMessage(), Map.of(), fields);
    }

    /**
     * Translates an optimistic locking race in a VPCR write into a conflict.
     * @return conflict problem details
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ErrorApi> optimisticLockConflict() {
        return ProblemResponses.coded(HttpStatus.CONFLICT, PracticalErrorCode.CONFLICT,
                "The resource was changed concurrently; reload before retrying");
    }
}
