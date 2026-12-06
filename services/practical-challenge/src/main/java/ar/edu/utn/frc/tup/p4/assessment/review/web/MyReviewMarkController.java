package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptReviewMarkService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyReviewMarkResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * The review mark a student may read on their own attempt.
 *
 * <p>Only the owner reaches it, and only the student projection leaves: the mark identifier,
 * the author and the cited facts stay on the teacher side, so the network response cannot be
 * used to learn what the review was built on. A mark that is still open, or was withdrawn,
 * answers 204: the student never sees a decision before the professor affirms it.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts/{attemptId}/review-mark")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MyReviewMarkController {

    /** Model of the marks. */
    private final AttemptReviewMarkService reviewMarks;

    /** Attempts, to resolve the owner. */
    private final AttemptJpaRepository attempts;

    /** Organization ownership for the student attempt path. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks for the student attempt path.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Reads the affirmed mark of the caller's own attempt.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @return the mark, or 204 when there is none to show
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.my-attempt.read", legacyRoles = {"STUDENT"})
    @GetMapping
    public ResponseEntity<MyReviewMarkResponse> mine(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> organizationAccess == null ? new EvidenceAttemptNotFoundException(attemptId)
                        : organizationAccess.missingResource(new EvidenceAttemptNotFoundException(attemptId)));
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        if (!AttemptOwnership.isOwner(attempt, callerId)) {
            throw new AssessmentAccessDeniedException();
        }
        Optional<AttemptReviewMark> mark = reviewMarks.visibleToStudent(attemptId);
        return mark.map(MyReviewMarkResponse::from).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
