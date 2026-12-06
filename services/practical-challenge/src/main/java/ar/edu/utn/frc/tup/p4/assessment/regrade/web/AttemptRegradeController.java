package ar.edu.utn.frc.tup.p4.assessment.regrade.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.AttemptRegradeService;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.web.dto.CreateRegradeRequest;
import ar.edu.utn.frc.tup.p4.assessment.regrade.web.dto.RegradeListResponse;
import ar.edu.utn.frc.tup.p4.assessment.regrade.web.dto.RegradeResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Parameter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Teacher re-correction of a submitted attempt. Only the professor assigned to the attempt's cohort
 * can ask for one or read it, with the same policy as the code review. The route is off unless
 * {@code app.regrade.enabled} is true; when it is off, the paths do not exist and answer 404.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/regrades")
@ConditionalOnProperty(prefix = "app.regrade", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptRegradeController {

    /** Use case of the re-correction. */
    private final AttemptRegradeService regrades;

    /** Attempts, to resolve the cohort of the access policy. */
    private final AttemptJpaRepository attempts;

    /** Shared authorization of the teacher-facing reads. */
    private final EvidenceAccessPolicy accessPolicy;

    /**
     * Re-corrects the attempt with the suggestions of one published review.
     * @param attemptId the attempt
     * @param request the review to apply
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return 201 with the finished re-correction, or 202 with it while it is pending
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.regrade.write", legacyRoles = {"PROFESSOR"})
    @PostMapping
    public ResponseEntity<RegradeResponse> request(@PathVariable String attemptId,
            @RequestBody CreateRegradeRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        AttemptRegrade regrade = regrades.request(attemptId, callerId, request.codeReviewId());
        HttpStatus status = regrade.status() == RegradeStatus.PENDING ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(RegradeResponse.from(regrade));
    }

    /**
     * Lists the re-corrections of the attempt, the newest first.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the re-corrections
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.regrade.read", legacyRoles = {"PROFESSOR"})
    @GetMapping
    public ResponseEntity<RegradeListResponse> listRegrades(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok(RegradeListResponse.from(regrades.view(attemptId)));
    }

    /**
     * Reads one re-correction of the attempt.
     * @param attemptId the attempt
     * @param regradeId the re-correction
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the re-correction
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.regrade.read", legacyRoles = {"PROFESSOR"})
    @GetMapping("/{regradeId}")
    public ResponseEntity<RegradeResponse> getRegrade(@PathVariable String attemptId, @PathVariable UUID regradeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok(RegradeResponse.from(regrades.find(attemptId, regradeId)));
    }

    private void authorize(String attemptId, String callerId, Authentication authentication) {
        AttemptEntity attempt = attempts.findById(attemptId)
                // This controller's advice does not cover the evidence exceptions (it answered 500); an
                // unknown attempt is the same 404 as an unknown re-correction, so it discloses nothing.
                .orElseThrow(() -> new RegradeNotFoundException(attemptId));
        if (!accessPolicy.canReadEvidence(callerId, authorities(authentication), attempt)) {
            throw new AssessmentAccessDeniedException();
        }
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }
}
