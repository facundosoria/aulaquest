package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptReviewMarkService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ChangeReviewMarkStateRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CreateReviewMarkRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewMarkResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Parameter;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Review marks of an attempt, written by an assigned professor.
 *
 * <p>The same access policy that authorizes the evidence read authorizes the mark: only a
 * professor with an active teaching assignment in the attempt's cohort writes or reads it.
 * The mark never changes the attempt score.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/review-marks")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ReviewMarkController {

    /** Model of the marks. */
    private final AttemptReviewMarkService reviewMarks;

    /** Attempts, to resolve the cohort of the access policy. */
    private final AttemptJpaRepository attempts;

    /** Shared authorization of the teacher-facing evidence reads. */
    private final EvidenceAccessPolicy accessPolicy;

    /**
     * Lists the marks of an attempt, newest first.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the marks
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.assessment-evidence.read", legacyRoles = {"PROFESSOR"})
    @GetMapping
    public ResponseEntity<List<ReviewMarkResponse>> list(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok(reviewMarks.list(attemptId).stream().map(ReviewMarkResponse::from).toList());
    }

    /**
     * Writes a mark, optionally affirming it at once.
     * @param attemptId the attempt
     * @param request the written mark
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the stored mark
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.review-mark.write", legacyRoles = {"PROFESSOR"})
    @PostMapping
    public ResponseEntity<ReviewMarkResponse> create(@PathVariable String attemptId,
            @RequestBody CreateReviewMarkRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        AttemptReviewMark mark = reviewMarks.create(attemptId,
                new AttemptReviewMarkService.CreateCommand(request.motive(), request.severity(),
                        request.rationale(), request.evidenceEventIds(), request.confirm()),
                callerId);
        return ResponseEntity.status(HttpStatus.CREATED).body(ReviewMarkResponse.from(mark));
    }

    /**
     * Moves one mark to another state.
     * @param attemptId the attempt
     * @param markId the mark
     * @param request the target state and an optional note
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the updated mark
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.review-mark.write", legacyRoles = {"PROFESSOR"})
    @PostMapping("/{markId}/state")
    public ResponseEntity<ReviewMarkResponse> changeState(@PathVariable String attemptId,
            @PathVariable UUID markId,
            @RequestBody ChangeReviewMarkStateRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        AttemptReviewMark mark = reviewMarks.changeState(attemptId, markId, request.state(), callerId,
                request.note());
        return ResponseEntity.ok(ReviewMarkResponse.from(mark));
    }

    private void authorize(String attemptId, String callerId, Authentication authentication) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> accessPolicy.missingResource(new EvidenceAttemptNotFoundException(attemptId)));
        if (!accessPolicy.canReadEvidence(callerId, authorities(authentication), attempt)) {
            throw new AssessmentAccessDeniedException();
        }
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }
}
