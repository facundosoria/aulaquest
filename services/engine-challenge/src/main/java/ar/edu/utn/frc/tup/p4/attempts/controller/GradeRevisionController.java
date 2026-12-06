package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.attempts.service.GradeRevisionQueries;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.GradeRevisionConflictResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.GradeRevisionPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.GradeRevisionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for staff reads of grade rectifications. */
@RestController
@RequestMapping("${app.api.private-path}")
@SuppressWarnings("PMD.CommentSize")
public class GradeRevisionController {
    /** Default page size of the administrative listings. */
    public static final int DEFAULT_PAGE_SIZE = 20;
    /** Largest page of the administrative listings. */
    public static final int MAX_PAGE_SIZE = 100;

    /** Grade revision reads. */
    private final GradeRevisionQueries queries;

    /** @param revisionQueries grade revision reads */
    public GradeRevisionController(GradeRevisionQueries revisionQueries) {
        queries = revisionQueries;
    }

    /** Lists the grade revisions received for one attempt.
     * @param challengeId challenge from the route
     * @param attemptId attempt from the route
     * @param authentication Gateway identity
     * @return revisions in academic order
     */
    @GetMapping("/challenges/{challengeId}/intentos/{attemptId}/rectificaciones")
    @RequirePermission(value = "engine-challenge.attempt.grade", legacyRoles = {"PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "listAttemptGradeRevisions", summary = "List the grade rectifications of an attempt",
            description = "Every revision received from the academic authority, with the Motor values it "
                    + "replaced and produced and its state: PENDING, APPLIED, SUPERSEDED or CONFLICT. "
                    + "Professors must be assigned to the attempt's course.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Revisions returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity"),
            @ApiResponse(responseCode = "403", description = "Professor not assigned to the course"),
            @ApiResponse(responseCode = "404", description = "Attempt not found for that challenge")
    })
    public ResponseEntity<List<GradeRevisionResponse>> attemptHistory(
            @PathVariable UUID challengeId, @PathVariable UUID attemptId, Authentication authentication) {
        return ResponseEntity.ok(queries.attemptHistory(challengeId, attemptId, CurrentUser.from(authentication)));
    }

    /** Lists revisions in one state, for manual resolution.
     * @param status revision state
     * @param minAgeMinutes only revisions received at least this many minutes ago
     * @param pageable page request
     * @param authentication Gateway identity
     * @return oldest revisions first
     */
    @GetMapping("/admin/rectifications")
    @RequirePermission(value = "engine-challenge.grade-revision.admin", legacyRoles = {"ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "listGradeRevisionsByStatus", summary = "List grade rectifications by state",
            description = "Administrative listing of revisions left PENDING or in CONFLICT, oldest first, "
                    + "to resolve them by hand.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Revisions returned"),
            @ApiResponse(responseCode = "400", description = "Unknown state or negative minimum age"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity"),
            @ApiResponse(responseCode = "403", description = "ADMIN role required")
    })
    public ResponseEntity<GradeRevisionPageResponse<GradeRevisionResponse>> byStatus(
            @Parameter(description = "PENDING, APPLIED, SUPERSEDED or CONFLICT")
            @RequestParam(defaultValue = "CONFLICT") @Pattern(regexp = "PENDING|APPLIED|SUPERSEDED|CONFLICT")
            String status,
            @RequestParam(name = "min_age_minutes", defaultValue = "0") @PositiveOrZero long minAgeMinutes,
            @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable, Authentication authentication) {
        return ResponseEntity.ok(GradeRevisionPageResponse.of(
                queries.byStatus(status, Duration.ofMinutes(minAgeMinutes),
                        CurrentUser.organizationOf(authentication), bounded(pageable))));
    }

    /** Lists receipts that contradicted a stored revision.
     * @param pageable page request
     * @param authentication Gateway identity
     * @return newest contradictions first
     */
    @GetMapping("/admin/rectifications/conflicts")
    @RequirePermission(value = "engine-challenge.grade-revision.admin", legacyRoles = {"ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "listGradeRevisionConflicts", summary = "List contradictory grade rectifications",
            description = "Events or snapshots that reused an event, revision or audit identity with other "
                    + "content. They were not applied; the stored revision was kept.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Contradictions returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity"),
            @ApiResponse(responseCode = "403", description = "ADMIN role required")
    })
    public ResponseEntity<GradeRevisionPageResponse<GradeRevisionConflictResponse>> conflicts(
            @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable, Authentication authentication) {
        return ResponseEntity.ok(GradeRevisionPageResponse.of(
                queries.conflicts(CurrentUser.organizationOf(authentication), bounded(pageable))));
    }

    // The repository fixes the order; a client sort would add criteria or fail on unknown properties.
    private static Pageable bounded(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));
    }
}
