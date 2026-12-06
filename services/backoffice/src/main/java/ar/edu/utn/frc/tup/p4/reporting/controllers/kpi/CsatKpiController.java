package ar.edu.utn.frc.tup.p4.reporting.controllers.kpi;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CourseKpiPageRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static ar.edu.utn.frc.tup.p4.configs.OpenApiResponses.HTTP_BAD_REQUEST;
import static ar.edu.utn.frc.tup.p4.configs.OpenApiResponses.HTTP_FORBIDDEN;
import static ar.edu.utn.frc.tup.p4.configs.OpenApiResponses.HTTP_NOT_FOUND;
import static ar.edu.utn.frc.tup.p4.configs.OpenApiResponses.HTTP_OK;
import static ar.edu.utn.frc.tup.p4.configs.OpenApiResponses.HTTP_SERVER_ERROR;

/**
 * Controller of the CSAT KPIs (HU13). The roles open the door here; which
 * course a PROFESSOR may read is decided by the scope resolver in the service.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "KPIs", description = "HU13 - CSAT KPIs")
public class CsatKpiController {

    /** Description of the 500 answer of every route here. */
    private static final String SERVER_ERROR = "Internal Server Error";

    /** Use case of the CSAT KPIs. */
    private final CsatKpiService csatKpiService;

    // Hidden values (insufficient sample, survey still open) are null in the
    // body, abstentions included, never zero.
    /**
     * Returns the CSAT KPIs of a course.
     *
     * @param courseId course identifier
     * @return the KPIs of the course, or why they are hidden
     */
    @Operation(
            summary = "CSAT KPIs of a course",
            description = "Roles: `ADMIN`, `PROFESSOR` (own course only). The values are shown only with at "
                    + "least PAR-18 answers and once the survey closed, for every role. Otherwise only the "
                    + "number of answers is returned and the other values are null, abstentions included.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = HTTP_OK,
                    description = "KPIs of the course, or why they are hidden",
                    content = @Content(schema = @Schema(implementation = CsatKpiDto.class))),
            @ApiResponse(
                    responseCode = HTTP_BAD_REQUEST,
                    description = "Bad Request - invalid course identifier",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = "Forbidden - teacher not assigned to the course or insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = "Not Found - the course is outside the active organization",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/courses/{courseId}/kpis")
    @RequirePermission(value = BackofficePermissions.CSAT_READ, legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR})
    public ResponseEntity<CsatKpiDto> getCourseKpis(
            @Parameter(description = "Course identifier", required = true)
            @PathVariable("courseId") final String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }
        return ResponseEntity.ok(csatKpiService.getCourseKpis(courseId));
    }

    /**
     * Returns the organization view of the CSAT KPIs from the legacy platform route.
     *
     * @return the consolidated first, then one entry per course sorted by id
     */
    @Operation(
            summary = "Organization CSAT KPIs",
            description = "Role: `ADMIN` with a trusted organization context. This legacy route is scoped "
                    + "to that organization. The first entry is the consolidated, with course id `ALL`; then "
                    + "one entry per course, sorted by course id and never ranked. Each course follows the "
                    + "same visibility rules as the course view, and the consolidated adds only visible courses.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = HTTP_OK,
                    description = "Consolidated KPIs followed by the breakdown by course",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = CsatKpiDto.class)))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = "Forbidden - the caller is not an ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = "Not Found - trusted organization context is missing",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/platform")
    @RequirePermission(value = BackofficePermissions.CSAT_PLATFORM_READ, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<List<CsatKpiDto>> getPlatformKpis() {
        return ResponseEntity.ok(csatKpiService.getPlatformKpis());
    }

    /**
     * Returns only the consolidated CSAT KPIs of the organization.
     *
     * @return the consolidated, with course id {@code ALL}
     */
    @Operation(
            summary = "Consolidated organization CSAT KPIs",
            description = "Role: `ADMIN` with a trusted organization context. The same consolidated as the first "
                    + "entry of `GET /platform`, without the list of every course: for a screen that shows only "
                    + "the platform figures. It adds only the courses whose values are visible.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = HTTP_OK,
                    description = "Consolidated KPIs of the organization",
                    content = @Content(schema = @Schema(implementation = CsatKpiDto.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = "Forbidden - the caller is not an ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = "Not Found - trusted organization context is missing",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/platform/kpis")
    @RequirePermission(value = BackofficePermissions.CSAT_PLATFORM_READ, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<CsatKpiDto> getPlatformConsolidated() {
        return ResponseEntity.ok(csatKpiService.getPlatformConsolidated());
    }

    // POST because the admin screen may send thousands of course identifiers,
    // which do not fit a query string. It reads only: nothing is stored.
    /**
     * Returns one page of the KPIs by course of the platform view.
     *
     * @param request the courses, the status, the order and the page asked for
     * @return the page of courses, with the total of the matching ones
     */
    @Operation(
            summary = "Page of the organization CSAT KPIs by course",
            description = "Role: `ADMIN` with a trusted organization context. The courses of the platform "
                    + "view, without the consolidated, filtered and sorted before they are paged, so the "
                    + "total counts every matching course. The names and dates of the courses live in "
                    + "Courses: the screen sends the identifiers that match its search in `course_ids`, "
                    + "in the order it wants them when it sorts by name. Read only.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = HTTP_OK,
                    description = "One page of the KPIs by course",
                    content = @Content(schema = @Schema(implementation = PageDto.class))),
            @ApiResponse(
                    responseCode = HTTP_BAD_REQUEST,
                    description = "Bad Request - invalid courses, status, sort, page or size",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = "Forbidden - the caller is not an ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = "Not Found - trusted organization context is missing",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping("/platform/courses/query")
    @RequirePermission(value = BackofficePermissions.CSAT_PLATFORM_READ, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<PageDto<CsatKpiDto>> getPlatformCoursePage(
            @Valid @RequestBody final CourseKpiPageRequestDto request) {
        return ResponseEntity.ok(csatKpiService.getPlatformCoursePage(request));
    }
}
