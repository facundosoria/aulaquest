package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResultsPublicationService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for staff-triggered manual results publication (#614). */
@RestController
@SuppressWarnings("PMD.CommentSize")
@RequestMapping("${app.api.private-path}/courses/{courseId}/nodes/{nodeId}/challenges/{challengeId}")
public class AttemptResultsPublicationController {

    /** Structured logger for manual results publication controller tracing. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptResultsPublicationController.class);

    /** Manual publication use case. */
    private final AttemptResultsPublicationService publicationService;

    /**
     * Creates the manual results publication HTTP adapter.
     *
     * @param service manual results publication use case
     */
    public AttemptResultsPublicationController(AttemptResultsPublicationService service) {
        this.publicationService = service;
    }

    /**
     * Publishes closed attempt results of a node for the whole course or for one student.
     *
     * @param courseId course cohort identifier
     * @param nodeId roadmap node identifier
     * @param challengeId challenge identifier
     * @param request optional scope (student_id) and audit reason
     * @param authentication propagated Gateway identity
     * @return publication outcome with the number of attempts updated by this call
     */
    @PostMapping("/results-publication")
    @RequirePermission(value = "engine-challenge.attempt.grade", legacyRoles = {"PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "publishNodeAttemptResults",
            summary = "Publish closed attempt results for a roadmap node",
            description = "Manually reveals the score and verdict of already-closed (COMPLETED or FAILED) "
                    + "attempts of the node before the exam or challenge closes. Scoped to the whole course "
                    + "when student_id is omitted or null, or to a single student when provided. Idempotent: "
                    + "already published attempts are left untouched.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Results publication applied",
                    content = @Content(schema = @Schema(implementation = PublishAttemptResultsResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request body", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Access denied or professor not assigned to the course", content = @Content),
            @ApiResponse(responseCode = "404", description = "Course not found in organization", content = @Content)
    })
    public ResponseEntity<PublishAttemptResultsResponse> publishResults(
            @Parameter(description = "UUID of the course cohort", required = true)
            @PathVariable UUID courseId,
            @Parameter(description = "UUID of the roadmap node", required = true)
            @PathVariable UUID nodeId,
            @Parameter(description = "UUID of the challenge in the node", required = true)
            @PathVariable UUID challengeId,
            @Valid @RequestBody(required = false) PublishAttemptResultsRequest request,
            Authentication authentication) {
        CurrentUser current = CurrentUser.from(authentication);
        List<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        UUID studentId = request == null ? null : request.studentId();
        LOGGER.info("Publishing attempt results for course {} node {} challenge {} student {} by user {}",
                courseId, nodeId, challengeId, studentId, current.id());
        PublishAttemptResultsResponse response = publicationService.publish(
                current, roles, courseId, nodeId, challengeId, request);
        return ResponseEntity.ok(response);
    }
}
