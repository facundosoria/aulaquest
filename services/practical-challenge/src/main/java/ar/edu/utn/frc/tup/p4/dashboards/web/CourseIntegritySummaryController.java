package ar.edu.utn.frc.tup.p4.dashboards.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dashboards.application.CourseIntegritySummaryService;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The integrity summary of a course for the Submissions page of the front: per challenge, the submitted attempts
 * with a similarity alert, in one answer. It follows the rules of the integrity board: the evidence permission and
 * a teacher of the course. It holds no identities, so it leaves no evidence access audit.
 */
@Tag(name = "Course dashboards", description = "Aggregate teacher-facing figures per course")
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/attempts")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseIntegritySummaryController {

    /** Catalog permission for teacher-facing assessment evidence. */
    private static final String ASSESSMENT_EVIDENCE_READ_PERMISSION = "practical-challenge.assessment-evidence.read";

    /** Service building the summary. */
    private final CourseIntegritySummaryService service;

    /**
     * Reads the integrity summary of a course.
     * @param courseId the course cohort
     * @param cursor the last challenge of the previous page
     * @param limit challenges per page
     * @param callerId the gateway validated professor
     * @return the course totals and one page of challenges
     */
    @Operation(summary = "Read the similarity alerts per challenge of a course",
            description = "Per challenge, attempts_with_similarity_alert: the submitted attempts whose highest "
                    + "similarity with another student's submission of the course is MEDIUM or more. It reads the "
                    + "stored similarity only, not the behavior signals of the board. Only challenges with alerts "
                    + "are listed, with the challenge id of the attempt summary; totals add every page. Requires a "
                    + "PROFESSOR teaching the course; with multi-organization enforcement the course must belong to "
                    + "the caller organization. Paged by challenge id. Aggregates only, private no-store response.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The summary",
                    content = @Content(schema = @Schema(implementation = CourseIntegritySummaryResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid cursor or limit"),
            @ApiResponse(responseCode = "401", description = "Missing validated identity"),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Course not found in the caller organization"),
            @ApiResponse(responseCode = "503", description = "Course access cannot be confirmed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {"PROFESSOR"})
    @GetMapping("/integrity/summary")
    public ResponseEntity<CourseIntegritySummaryResponse> summary(@PathVariable String courseId,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok().header("Cache-Control", "private, no-store")
                .body(service.summarize(courseId, callerId, cursor, limit));
    }
}
