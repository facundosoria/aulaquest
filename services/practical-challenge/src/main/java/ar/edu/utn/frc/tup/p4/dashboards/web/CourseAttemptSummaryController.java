package ar.edu.utn.frc.tup.p4.dashboards.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dashboards.application.CourseAttemptSummaryService;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseAttemptSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

/**
 * Teacher dashboard of the attempts of a course (issue #256): deliveries, late deliveries, time to submit and
 * tutor usage, as aggregates only.
 */
@Tag(name = "Course dashboards", description = "Aggregate teacher-facing figures per course")
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/attempts")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseAttemptSummaryController {

    /** Service building the figures. */
    private final CourseAttemptSummaryService service;

    /**
     * Reads the aggregate attempt figures of a course.
     * @param courseId the course cohort
     * @param callerId the gateway validated person, absent for a service
     * @param authentication the caller authorities
     * @return the figures, never student identities, code or tutor content
     */
    @Operation(summary = "Read the attempt aggregates of a course",
            description = "Counts of attempts (total, submitted, in progress, late, pending review), time to submit "
                    + "(average and median minutes), tutor usage by interaction count and per challenge figures. "
                    + "A late attempt was submitted by the student after the deadline Motor recorded on it. "
                    + "A course without attempts answers status NO_DATA. Requires PROFESSOR (teaching the course), "
                    + "ADMIN or GESTOR. A service principal (Backoffice) reads it with the scope "
                    + "practical-challenge.course-attempt-summaries.read and must send the trusted X-Organization-Id; "
                    + "it needs no X-User-Id. The course must belong to the caller organization. "
                    + "Private no-store response.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Aggregates, or NO_DATA",
                    content = @Content(schema = @Schema(implementation = CourseAttemptSummaryResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing validated identity"),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Course not found in the caller organization"),
            @ApiResponse(responseCode = "503", description = "Course access cannot be confirmed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasAuthority('ROLE_PERSON') or (hasRole('MS') "
            + "and hasAuthority('practical-challenge.course-attempt-summaries.read'))")
    @RequirePermission(value = "practical-challenge.course-attempt-summary.read",
            legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"},
            serviceScopes = {"practical-challenge.course-attempt-summaries.read"})
    @GetMapping("/summary")
    public ResponseEntity<CourseAttemptSummaryResponse> summary(@PathVariable String courseId,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        CourseAttemptSummaryResponse body;
        if (CallerRoles.isMs(authentication)) {
            body = service.summarizeForService(courseId);
        } else {
            boolean canReadAnyCourse = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                    .anyMatch(Set.of("ROLE_ADMIN", "ROLE_GESTOR")::contains);
            body = service.summarize(courseId, callerId, canReadAnyCourse);
        }
        return ResponseEntity.ok().header("Cache-Control", "private, no-store").body(body);
    }
}
