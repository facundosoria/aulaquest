package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.OpenAttemptCountService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.OpenAttemptCountResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter that tells Cursos how many attempts of a course are still open (issue #125). */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/attempts")
public class OpenAttemptCountController {

    /** Open attempt count use case. */
    private final OpenAttemptCountService openAttemptCount;

    /** Creates the open attempt count HTTP adapter.
     * @param service open attempt count use case
     */
    public OpenAttemptCountController(OpenAttemptCountService service) {
        this.openAttemptCount = service;
    }

    /**
     * Counts the attempts of a course that have not reached a final state.
     *
     * <p>Service-to-service call: it requires the {@code attempts.open.read} scope.
     * A course without attempts, or an unknown one, answers 0. The Gateway-provided
     * {@code X-Organization-Id} is authoritative; an optional query value is checked against it.
     *
     * @param courseId course or cohort identifier
     * @param requestedOrganizationId optional organization compared with the Gateway header
     * @param challengeId optional challenge; when present only its attempts are counted
     * @param authentication Gateway identity holding the owning organization
     * @return 200 with the number of open attempts
     */
    @GetMapping("/open-count")
    @RequirePermission(value = "engine-challenge.attempt.read", serviceScopes = {"attempts.open.read"})
    @PreAuthorize("hasAuthority('attempts.open.read')")
    @Operation(
            operationId = "countOpenAttempts",
            summary = "Count the open attempts of a course",
            description = "Counts the attempts of the course in PROVISIONING, STARTED, SUBMITTED, "
                    + "EVALUATING or PENDING_MANUAL. Reachable with a service token carrying the "
                    + "attempts.open.read scope. The optional challenge_id query parameter restricts "
                    + "the count to that challenge. X-Organization-Id restricts the count; "
                    + "when organization_id is present in the query it must match that header. "
                    + "An unknown course answers 0.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Open attempt count returned",
                    content = @Content(schema = @Schema(implementation = OpenAttemptCountResponse.class))),
            @ApiResponse(responseCode = "400", description = "Malformed organization_id or challenge_id",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks the attempts.open.read scope",
                    content = @Content),
    })
    public OpenAttemptCountResponse countOpen(
            @PathVariable UUID courseId,
            @RequestParam(name = "organization_id", required = false) UUID requestedOrganizationId,
            @RequestParam(name = "challenge_id", required = false) UUID challengeId,
            Authentication authentication) {
        UUID organizationId = CurrentUser.organizationOf(authentication);
        return new OpenAttemptCountResponse(openAttemptCount.countOpen(organizationId, courseId, challengeId));
    }
}
