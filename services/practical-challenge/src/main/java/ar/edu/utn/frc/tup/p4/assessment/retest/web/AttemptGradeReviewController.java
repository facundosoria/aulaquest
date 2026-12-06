package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.GradeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.GradeReviewResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;

import io.swagger.v3.oas.annotations.Parameter;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets the student, and the professor who teaches the attempt, know that the grade was revised because the tests
 * of the challenge were corrected. It is a route of its own so the correction that the Motor and the front read
 * keeps its contract. A student reaches only their own attempts; another attempt answers as a missing one.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/grade-review")
@ConditionalOnProperty(prefix = "app.regrade", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptGradeReviewController {

    /** Role of a professor, as the correction read allows it. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Role of a student, as the correction read allows it. */
    private static final String STUDENT_ROLE = "STUDENT";

    /** Use case that reads the revisions of a grade. */
    private final GradeReviewService reviews;

    /**
     * Tells whether the grade of the attempt was revised.
     * @param attemptId the attempt
     * @param authentication the caller; a student can only read their own attempts
     * @return whether it was revised, when and how many times
     */
    @RequirePermission(value = "practical-challenge.correction.read", legacyRoles = {PROFESSOR_ROLE, STUDENT_ROLE})
    @GetMapping
    public ResponseEntity<GradeReviewResponse> read(@PathVariable String attemptId,
            @Parameter(hidden = true) Authentication authentication) {
        return ResponseEntity.ok(GradeReviewResponse.from(reviews.read(attemptId, authentication.getName(),
                CallerRoles.isStudentOnly(authentication))));
    }
}
