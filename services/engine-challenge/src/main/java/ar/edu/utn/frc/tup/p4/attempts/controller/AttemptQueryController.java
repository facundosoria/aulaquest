package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentCorrectionReleaseResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for querying the result of a single attempt (G09-HU29). */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/intentos")
public class AttemptQueryController {

    /** Primary service ID for theoretical challenges (T04). */
    public static final String THEORETICAL_SERVICE_ID = "theoretical-challenge-service";

    /** Alternate service ID accepted in tests and legacy contracts. */
    public static final String ALT_THEORETICAL_SERVICE_ID = "challenges-theoretical-service";

    /** Dedicated scope for remote theoretical corrections. */
    public static final String THEORETICAL_CORRECTION_SCOPE = "theoretical-challenge.correction.request";

    /** Scope for reading the student correction release decision. */
    private static final String STUDENT_REVIEW_SCOPE = "engine-challenge.attempt.student-review.read";

    /** Media type of the RFC 9457 problem details returned for business errors. */
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

    /** Attempt result query use case. */
    private final AttemptQueryService attemptQueryService;

    /** Creates the attempt query HTTP adapter.
     * @param queryService attempt result query use case
     */
    public AttemptQueryController(AttemptQueryService queryService) {
        this.attemptQueryService = queryService;
    }

    /**
     * Returns the result of a single attempt.
     *
     * <p>Students may only query their own attempts. Professors must be assigned
     * to the attempt's course. Admins have unrestricted access.
     * When correction is still pending, score, verdict, coins and experience are null.
     *
     * @param challengeId challenge from the request URL
     * @param attemptId attempt to consult
     * @param authentication Gateway-provided identity
     * @return 200 with the attempt result
     */
    @GetMapping("/{attemptId}")
    @RequirePermission(value = "engine-challenge.attempt.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN"},
            serviceScopes = {THEORETICAL_CORRECTION_SCOPE})
    @PreAuthorize(GatewayPrincipal.PERSON + " "
            + "or (hasRole('MS') and (authentication.name == '" + THEORETICAL_SERVICE_ID + "' "
            + "or authentication.name == '" + ALT_THEORETICAL_SERVICE_ID + "' "
            + "or hasAuthority('" + THEORETICAL_CORRECTION_SCOPE + "')))")
    @Operation(
            operationId = "getAttemptResult",
            summary = "Query the result of a challenge attempt",
            description = "Returns the attempt state and, when correction is complete, the score, "
                    + "verdict and rewards. Students see only their own attempts; professors must be "
                    + "assigned to the attempt's course; service tokens (MS) may query theoretical attempts.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Attempt result returned",
                    content = @Content(
                            schema = @Schema(implementation = AttemptResultResponse.class),
                            examples = {
                                    @ExampleObject(
                                            name = "pending",
                                            summary = "Correction pending — score and rewards are null",
                                            value = """
                                                    {
                                                      "attempt_id": "b1c2d3e4-0000-0000-0000-000000000001",
                                                      "challenge_id": "a0b1c2d3-0000-0000-0000-000000000001",
                                                      "student_id": "f1e2d3c4-0000-0000-0000-000000000001",
                                                      "course_id": "c3d4e5f6-0000-0000-0000-000000000001",
                                                      "attempt_number": 1,
                                                      "category": "NORMAL",
                                                      "status": "SUBMITTED",
                                                      "started_at": "2026-10-03T10:00:00",
                                                      "submitted_at": "2026-10-03T10:45:00",
                                                      "completed_at": null,
                                                      "resolution_duration_seconds": 2700,
                                                      "score": null,
                                                      "verdict": null,
                                                      "coins": null,
                                                      "experience": null,
                                                      "closure_reason": null,
                                                      "correction_deadline": "2026-10-06T10:45:00Z"
                                                    }"""),
                                    @ExampleObject(
                                            name = "corrected",
                                            summary = "Correction complete — full result with score and rewards",
                                            value = """
                                                    {
                                                      "attempt_id": "b1c2d3e4-0000-0000-0000-000000000002",
                                                      "challenge_id": "a0b1c2d3-0000-0000-0000-000000000001",
                                                      "student_id": "f1e2d3c4-0000-0000-0000-000000000001",
                                                      "course_id": "c3d4e5f6-0000-0000-0000-000000000001",
                                                      "attempt_number": 1,
                                                      "category": "NORMAL",
                                                      "status": "COMPLETED",
                                                      "started_at": "2026-10-03T10:00:00",
                                                      "submitted_at": "2026-10-03T10:45:00",
                                                      "completed_at": "2026-10-03T11:00:00",
                                                      "resolution_duration_seconds": 2700,
                                                      "score": 8.50,
                                                      "verdict": "PASSED",
                                                      "coins": 10.00,
                                                      "experience": 50,
                                                      "closure_reason": null,
                                                      "correction_deadline": null
                                                    }""")
                            })),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Student querying another student's attempt, professor not assigned, "
                            + "or service querying practical challenge",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404",
                    description = "Attempt not found for that challenge",
                    content = @Content)
    })
    public ResponseEntity<AttemptResultResponse> getAttemptResult(
            @PathVariable UUID challengeId,
            @PathVariable UUID attemptId,
            Authentication authentication) {
        boolean isService = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_MS".equals(a.getAuthority()));
        if (isService && !isAuthorizedTheoreticalService(authentication)) {
            throw new AccessDeniedException(
                    "Service identity or scope not authorized for theoretical attempt query");
        }
        boolean isStudent = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_STUDENT".equals(a.getAuthority()));
        boolean isProfessor = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_PROFESSOR".equals(a.getAuthority()));
        CurrentUser caller = isService ? null : CurrentUser.from(authentication);
        // A loose permission does not turn an unclassified person into an administrator.
        boolean requiresCourseAccess = isProfessor || (caller != null && !isStudent && !caller.admin());
        UUID callerOrganization = caller == null
                ? CurrentUser.organizationOf(authentication) : caller.organizationId();
        AttemptResultResponse response = attemptQueryService.getResult(challengeId, attemptId,
                caller == null ? null : caller.id(), callerOrganization,
                isStudent, requiresCourseAccess, isService);
        return ResponseEntity.ok(response);
    }

    /** Returns only the student correction release decision.
     * @param challengeId challenge from the request URL
     * @param attemptId attempt to consult
     * @param authentication scoped service identity with the asserted organization
     * @return the attempt identity and its correction release decision
     */
    @GetMapping("/{attemptId}/student-review-verdict")
    @RequirePermission(value = "engine-challenge.attempt.read", serviceScopes = {STUDENT_REVIEW_SCOPE})
    @PreAuthorize(GatewayPrincipal.SERVICE + " and hasRole('MS') and hasAuthority('" + STUDENT_REVIEW_SCOPE + "')")
    @Operation(operationId = "getStudentReviewVerdict", summary = "Query the theoretical correction release decision",
            description = "Requires a service token with the engine-challenge.attempt.student-review.read scope "
                    + "and the attempt's organization. Returns the challenge's current release policy and whether correction "
                    + "is currently visible to the student, without scores, verdicts or rewards.",
            tags = {"attempt-controller"})
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Student correction release decision returned",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = StudentCorrectionReleaseResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403", description = "Scoped service required; practical attempts are forbidden",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found for that organization and challenge",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public StudentCorrectionReleaseResponse getStudentCorrectionRelease(
            @PathVariable UUID challengeId, @PathVariable UUID attemptId, Authentication authentication) {
        return attemptQueryService.getStudentCorrectionRelease(challengeId, attemptId,
                CurrentUser.organizationOf(authentication));
    }

    private boolean isAuthorizedTheoreticalService(Authentication authentication) {
        String name = authentication.getName();
        if (THEORETICAL_SERVICE_ID.equals(name) || ALT_THEORETICAL_SERVICE_ID.equals(name)) {
            return true;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> THEORETICAL_CORRECTION_SCOPE.equals(a.getAuthority()));
    }
}
