package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.CourseArchiveReadinessService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseArchiveReadinessResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Service-to-service archive check requested by Cursos in issue #222. */
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/archive-readiness")
public class CourseArchiveReadinessController {

    /** Course-wide readiness use case. */
    private final CourseArchiveReadinessService readiness;

    /** Creates the HTTP adapter.
     * @param service archive-readiness use case
     */
    public CourseArchiveReadinessController(CourseArchiveReadinessService service) {
        this.readiness = service;
    }

    /** Returns the engine's pending work for one cohort.
     * @param courseId Courses courseCohortId
     * @param requestedOrganizationId optional organization must match header
     * @param authentication Gateway identity holding the owning organization
     * @return aggregated archive readiness
     */
    @GetMapping
    @RequirePermission(value = "engine-challenge.attempt.read", serviceScopes = {"attempts.archive.read"})
    @PreAuthorize("hasRole('MS') and authentication.name == 'course-service' "
            + "and hasAuthority('attempts.archive.read')")
    @Operation(operationId = "getCourseArchiveReadiness",
            summary = "Check cohort archive readiness",
            description = "Requires course-service identity and attempts.archive.read scope via the Gateway, "
                    + "with token audience engine-challenge-service and organization from X-Organization-Id. "
                    + "If organization_id is present in the query it must match that header. "
                    + "Counts only that organization's non-deleted attempts in "
                    + "PROVISIONING, STARTED, SUBMITTED, EVALUATING and PENDING_MANUAL as open. "
                    + "PARTIAL_PENDING is represented by SUBMITTED. Each COMPLETED attempt requires "
                    + "a non-deleted result with score and PASSED or FAILED verdict, including optional, "
                    + "RECOVERY and LLM attempts. Exceptional FAILED closures need no score. Unstarted "
                    + "challenges are not tracked. Unknown cohorts return zero counters and ready=true. "
                    + "See docs/contracts/course-archive-readiness.md for the complete contract.",
            tags = {"attempt-controller"})
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Archive readiness returned",
                    content = @Content(schema = @Schema(implementation = CourseArchiveReadinessResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid cohort UUID", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403", description = "Wrong service identity or missing scope",
                    content = @Content),
            @ApiResponse(responseCode = "503", description = "Persistence unavailable",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public CourseArchiveReadinessResponse summarize(
            @PathVariable UUID courseId,
            @RequestParam(name = "organization_id", required = false) UUID requestedOrganizationId,
            Authentication authentication) {
        UUID organizationId = CurrentUser.organizationOf(authentication);
        return readiness.summarize(organizationId, courseId);
    }
}
