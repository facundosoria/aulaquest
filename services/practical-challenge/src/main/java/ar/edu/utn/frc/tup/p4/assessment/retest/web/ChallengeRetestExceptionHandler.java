package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.web.AttemptRegradeExceptionHandler;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Answers the retest controller and the grade-review route with the same problems as the teacher re-correction: a rejected field is a
 * 400 with its code, a state that does not allow the operation is a 409, and a deployment without a runner is
 * a 503. It inherits those mappings instead of repeating them, so both routes answer alike.
 *
 * <p>A challenge that does not exist, one the caller does not teach, one of another organization and an
 * attempt that is not part of the challenge, or that is not the student's, all answer the same 404, so the answer
 * never says which of them exists. A read-only teacher of the cohort sees the retests but gets a 403 when asking for,
 * authorizing, retrying or confirming one.
 */
@RestControllerAdvice(assignableTypes = {ChallengeRetestController.class, AttemptGradeReviewController.class,
        CohortRetestController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeRetestExceptionHandler extends AttemptRegradeExceptionHandler {

    /**
     * Answers a challenge, batch or attempt the caller cannot reach with 404.
     * @param exception the missing challenge or attempt
     * @return the 404 problem, the same for every case
     */
    @ExceptionHandler({PracticalChallengeNotFoundException.class, EvidenceAttemptNotFoundException.class,
            AttemptNotFoundException.class, ResourceNotFoundException.class})
    ResponseEntity<ErrorApi> notFound(RuntimeException exception) {
        return ProblemResponses.problem(HttpStatus.NOT_FOUND, "retest-not-found",
                "The challenge, the batch or the attempt was not found.");
    }

    /**
     * Answers a course service that cannot say whether the course of an attempt is closed with 503. The
     * attempts already settled stay settled, and confirming again continues with the rest.
     * @param exception the unavailable course service
     * @return the 503 problem naming the course service
     */
    @ExceptionHandler(CourseCohortUnavailableException.class)
    ResponseEntity<ErrorApi> courseUnavailable(CourseCohortUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "course-unavailable", exception.getMessage(), Map.of("dependency", "courses"));
    }

    /**
     * Answers a teacher who may see the retests of the challenge but not ask for or confirm one with 403.
     * @param exception the challenge that may not be edited
     * @return the 403 problem
     */
    @ExceptionHandler(PracticalChallengeEditForbiddenException.class)
    ResponseEntity<ErrorApi> editForbidden(PracticalChallengeEditForbiddenException exception) {
        return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN,
                exception.getMessage());
    }
}
