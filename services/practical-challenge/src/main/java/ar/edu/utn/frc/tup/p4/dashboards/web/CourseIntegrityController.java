package ar.edu.utn.frc.tup.p4.dashboards.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dashboards.application.CourseIntegrityService;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegrityResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.stream.Collectors;

/**
 * Teacher board of the integrity signals of a challenge in a course. It extends the course attempt dashboard with
 * the same teaching-assignment and organization checks, and it leaves a row in the evidence access audit for every
 * attempt it returns, because it exposes how many signals each attempt has.
 */
@Tag(name = "Course dashboards", description = "Aggregate teacher-facing figures per course")
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/attempts")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class CourseIntegrityController {

    /** Catalog permission for teacher-facing assessment evidence. */
    private static final String ASSESSMENT_EVIDENCE_READ_PERMISSION = "practical-challenge.assessment-evidence.read";

    /** Legacy role accepted while authorization is off or in shadow mode. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Service building the page. */
    private final CourseIntegrityService service;

    /** Append-only access audit. */
    private final EvidenceAccessAuditService auditService;

    /** Source IP resolver. */
    private final ClientIpResolver clientIpResolver;

    /**
     * Reads one page of the integrity board.
     * @param courseId the course cohort
     * @param challengeId the challenge
     * @param cursor the last attempt of the previous page
     * @param limit rows per page
     * @param search keeps only the attempts whose student or attempt id contains this text
     * @param callerId the gateway validated professor
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @return one row per attempt with its signal counts and highest similarity
     */
    @Operation(summary = "Read the integrity board of a challenge in a course",
            description = "One row per attempt: signals to review, signals about the evidence, highest similarity "
                    + "with another submission of the course and where the attempt ran. It ranks what to open "
                    + "first; it has no score and no verdict. The optional search keeps the attempts whose student or attempt id "
                    + "contains the text, without changing the cursor or the order. Requires a PROFESSOR teaching the course; with "
                    + "multi-organization enforcement the course must belong to the caller organization. Paged "
                    + "by attempt id.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "One page of the board",
                    content = @Content(schema = @Schema(implementation = CourseIntegrityResponse.class))),
            @ApiResponse(responseCode = "400", description = "Missing challenge or invalid cursor, limit or search"),
            @ApiResponse(responseCode = "403", description = "Not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Course not found in the caller organization")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/integrity")
    public ResponseEntity<CourseIntegrityResponse> integrity(@PathVariable String courseId,
            @RequestParam(name = "challenge_id") String challengeId,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "search", required = false) String search,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        CourseIntegrityResponse body = service.board(courseId, challengeId, cursor, limit, search, callerId);
        String roles = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(authority -> !"ROLE_PERSON".equals(authority)).collect(Collectors.joining(","));
        String address = clientIpResolver.resolve(request);
        for (CourseIntegrityResponse.Row row : body.attempts()) {
            auditService.granted(new EvidenceAccessAuditService.Read(row.attemptId(), callerId, roles,
                    "INTEGRITY_BOARD", null, row.priorityCount(), address));
        }
        return ResponseEntity.ok().header("Cache-Control", "private, no-store").body(body);
    }
}
