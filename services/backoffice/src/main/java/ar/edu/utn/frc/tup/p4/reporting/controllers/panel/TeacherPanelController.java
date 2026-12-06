package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.TeacherPanelService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller for the teacher panel of a course (HU12).
 * Exposes endpoints for teachers and administrators to monitor student
 * progress and risk.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "Teacher panel", description = "HU12 - panel of one course, or of the whole platform for ADMIN")
public class TeacherPanelController {

    /** Service for aggregating teacher panel data. */
    private final TeacherPanelService teacherPanelService;

    /**
     * Retrieves the teacher panel for the requested course.
     *
     * @param courseId course identifier
     * @return teacher panel response containing student activity and course metrics
     */
    @Operation(
            summary = "Teacher panel of a course",
            description = "Roles: `ADMIN`, `PROFESSOR` and `GESTOR` (own course only). "
                    + "Returns students with their risk level and course aggregates.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Panel of the course",
                    content = @Content(schema = @Schema(implementation = TeacherPanelResponseDto.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - invalid course identifier",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - teacher not assigned to course or insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - course does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/courses/{courseId}/teacher")
    @RequirePermission(value = BackofficePermissions.REPORTS_READ,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<TeacherPanelResponseDto> getTeacherPanel(
            @Parameter(description = "Course identifier", required = true)
            @PathVariable("courseId") final String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }
        return ResponseEntity.ok(teacherPanelService.getTeacherPanel(courseId));
    }
}
