package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptReviewPackageService;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewPackageResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Review package of a delivered attempt, read by an assigned professor from the delivery tab.
 *
 * <p>The same policy that authorizes the evidence and the code review authorizes this read: only a
 * professor with an active teaching assignment in the attempt cohort. The package is the gate for
 * the desktop reviewer entry, so it answers even when the attempt has no delivery.</p>
 */
@Tag(name = "Attempt review", description = "Review package and desktop reviewer mode of an attempt")
@RestController
@RequestMapping("${app.api.private-path}/attempts/{attemptId}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ReviewPackageController {

    /** Permission required to read the review package. */
    private static final String REVIEW_READ = "practical-challenge.code-review.read";

    /** Legacy role retained while permission enforcement is disabled. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Package use case. */
    private final AttemptReviewPackageService packages;

    /** Attempts, to resolve the cohort of the access policy. */
    private final AttemptJpaRepository attempts;

    /** Shared authorization of the teacher-facing reads. */
    private final EvidenceAccessPolicy accessPolicy;

    /**
     * Reads the review package of an attempt.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the package
     */
    @Operation(summary = "Read the review package of an attempt",
            description = "Frozen commit, review mode and correction summary of a delivered attempt. "
                    + "Private and no-store: it drives the desktop reviewer entry.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Review package",
                    content = @Content(schema = @Schema(implementation = ReviewPackageResponse.class))),
            @ApiResponse(responseCode = "403", description = "The caller does not teach the attempt course"),
            @ApiResponse(responseCode = "404", description = "The attempt does not exist")
    })
    @RequirePerson
    @RequirePermission(value = REVIEW_READ, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/review-package")
    public ResponseEntity<ReviewPackageResponse> read(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(packages.packageOf(attemptId));
    }

    private void authorize(String attemptId, String callerId, Authentication authentication) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new EvidenceAttemptNotFoundException(attemptId));
        Set<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        if (!accessPolicy.canReadEvidence(callerId, roles, attempt)) {
            throw new AssessmentAccessDeniedException();
        }
    }
}
