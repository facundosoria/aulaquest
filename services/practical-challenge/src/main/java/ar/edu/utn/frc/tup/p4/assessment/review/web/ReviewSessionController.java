package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.IssuedReviewSession;
import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewSessionService;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * One-time review codes a teacher asks for from the delivery tab of a practical attempt.
 */
@Tag(name = "Attempt review", description = "Review package and desktop reviewer mode of an attempt")
@RestController
@RequestMapping("${app.api.private-path}/attempts/{attemptId}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ReviewSessionController {

    /** Permission required to issue a review code. */
    private static final String REVIEW_WRITE = "practical-challenge.code-review.write";

    /** Permission required to read the review session. */
    private static final String REVIEW_READ = "practical-challenge.code-review.read";

    /** Legacy role retained while permission enforcement is disabled. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Review code use case. */
    private final ReviewSessionService sessions;

    /** Commands that start the desktop app. */
    private final ReviewLaunchCommandFactory commands;

    /** Attempts, to resolve the cohort of the access policy. */
    private final AttemptJpaRepository attempts;

    /** Shared authorization of the teacher-facing reads. */
    private final EvidenceAccessPolicy accessPolicy;

    /**
     * Issues a one-time code that opens the attempt in the desktop reviewer mode.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the code, its expiry and the launch link
     */
    @Operation(summary = "Issue a review code",
            description = "Issues a one-time code, valid for a few minutes, that opens the frozen submission in "
                    + "the desktop reviewer mode. A previous code of the attempt stops working.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Code issued",
                    content = @Content(schema = @Schema(implementation = ReviewSessionResponse.class))),
            @ApiResponse(responseCode = "403", description = "The caller does not teach the attempt course"),
            @ApiResponse(responseCode = "404", description = "The attempt does not exist"),
            @ApiResponse(responseCode = "409", description = "The delivery cannot run in the desktop reviewer mode",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "The review environment is not available",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/review-sessions")
    public ResponseEntity<ReviewSessionResponse> issue(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        IssuedReviewSession issued = sessions.issue(attemptId, callerId);
        ReviewSessionResponse response = sessions.response(issued,
                commands.windowsCommand().orElse(null),
                commands.unixCommand().orElse(null));
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    /**
     * Lifecycle of the live desktop review of an attempt for the web.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the token status, inactive when there is no live desktop review
     */
    @Operation(summary = "Read the desktop review session",
            description = "Expiry of the desktop review token and whether its last-minutes extension is available. "
                    + "It never carries the token.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Session status",
                    content = @Content(schema = @Schema(implementation = ReviewSessionStatusResponse.class))),
            @ApiResponse(responseCode = "403", description = "The caller does not teach the attempt course"),
            @ApiResponse(responseCode = "404", description = "The attempt does not exist")
    })
    @RequirePerson
    @RequirePermission(value = REVIEW_READ, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/review-sessions/current")
    public ResponseEntity<ReviewSessionStatusResponse> current(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(sessions.activeStatus(attemptId, callerId));
    }

    /**
     * Extends the live desktop review by one configured step.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the new status
     */
    @Operation(summary = "Extend the desktop review session",
            description = "Adds one configured step to the live desktop review token during its last minutes.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Extended session",
                    content = @Content(schema = @Schema(implementation = ReviewSessionStatusResponse.class))),
            @ApiResponse(responseCode = "403", description = "The caller does not teach the attempt course"),
            @ApiResponse(responseCode = "404", description = "The attempt does not exist"),
            @ApiResponse(responseCode = "409", description = "No live review, too early or maximum reached",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/review-sessions/extend")
    public ResponseEntity<ReviewSessionStatusResponse> extend(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(sessions.extendActive(attemptId, callerId));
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
