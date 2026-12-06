package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStudentResponse;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewContentStudentService;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Reads the immutable VPCR content pinned to a student attempt. */
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/attempts/{attempt_id}/review-challenge")
public class ReviewContentStudentController {
    /** Application service for versioned VPCR content. */
    private final ReviewContentStudentService service;

    /** Returns the student-safe content for the authenticated attempt owner.
     * @param attemptId attempt identifier
     * @param authentication authenticated student
     * @return pinned content or not found
     */
    @GetMapping
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.read", legacyRoles = {"STUDENT"})
    public ResponseEntity<ReviewContentStudentResponse> get(
            @PathVariable("attempt_id") String attemptId, Authentication authentication) {
        return service.findReadyContentForAttempt(attemptId, authentication.getName())
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge content not found"));
    }
}
