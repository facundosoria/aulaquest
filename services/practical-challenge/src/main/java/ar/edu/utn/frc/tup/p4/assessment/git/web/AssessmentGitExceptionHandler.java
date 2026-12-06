package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The CON-600 answer of a Git transport refusal raised inside a controller. The
 * authentication filter answers its own refusals because an exception thrown in a
 * filter never reaches an advice.
 */
@RestControllerAdvice(assignableTypes = {AssessmentGitController.class, GitChallengeController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class AssessmentGitExceptionHandler {

    /**
     * Maps a Git transport failure to its problem+json answer, with the
     * {@code Retry-After} hint when the failure retries.
     * @param failure the transport failure
     * @return the public error response
     */
    @ExceptionHandler(GitProxyException.class)
    ResponseEntity<ErrorApi> refusal(GitProxyException failure) {
        HttpStatus status = HttpStatus.valueOf(failure.failure().httpStatus());
        ResponseEntity.BodyBuilder answer = ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (failure.failure().retryAfterSeconds() > 0) {
            answer.header(HttpHeaders.RETRY_AFTER, String.valueOf(failure.failure().retryAfterSeconds()));
        }
        return answer.body(GitProblems.body(failure));
    }
}
