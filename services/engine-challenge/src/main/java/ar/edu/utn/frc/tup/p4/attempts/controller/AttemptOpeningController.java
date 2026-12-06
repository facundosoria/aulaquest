package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for opening and resuming student attempts. */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/intentos")
public class AttemptOpeningController {
    /** Media type of the existing business error contract. */
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";
    /** Attempt opening use case. */
    private final AttemptOpeningService attempts;

    /** Creates the HTTP adapter.
     * @param openingService attempt opening use case
     */
    public AttemptOpeningController(AttemptOpeningService openingService) {
        attempts = openingService;
    }

    /** Starts or resumes an attempt for the authenticated student.
     * @param challengeId challenge from the route
     * @param request course, node, and attempt type
     * @param authentication propagated Gateway identity
     * @return created or resumed attempt
     */
    @PostMapping
    @RequirePermission(value = "engine-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "start", summary = "Start or resume a challenge attempt",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Attempt started, resumed, or preparing its workspace",
                    content = @Content(schema = @Schema(implementation = AttemptResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Missing identity",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Student is not eligible",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Challenge not found",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409",
                    description = "Challenge or attempt conflict, or Accounting rejected the reservation "
                            + "(type accounting-reservation-rejected, Accounting code in reason)",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422",
                    description = "The student has no Git account configured for the course provider "
                            + "(type student-git-not-configured, params.provider)",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "502", description = "A dependency rejected the request or answered "
                    + "an invalid response",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Roadmap or Accounting unavailable",
                    content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<AttemptResponse> start(
            @PathVariable UUID challengeId,
            @Valid @RequestBody AttemptStartRequest request,
            Authentication authentication) {
        CurrentUser current = CurrentUser.from(authentication);
        AttemptResponse response = attempts.start(current.id(), current.organizationId(), challengeId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
