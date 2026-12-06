package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReversal;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalResponse;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for professor- and administrator-requested reversals. */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/intentos")
public class AttemptReversalController {
    /** Structured logger for attempt reversal controller tracing. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptReversalController.class);

    /** Reversal use case for staff-requested compensations. */
    private final AttemptReversal reversals;

    /** Creates the reversal HTTP adapter.
     * @param reversalUseCase reversal use case
     */
    public AttemptReversalController(AttemptReversal reversalUseCase) {
        reversals = reversalUseCase;
    }

    /** Requests the reversal of an attempt Accounting already settled.
     * @param challengeId challenge from the route
     * @param attemptId attempt to reverse
     * @param request reason for the reversal
     * @param authentication propagated Gateway identity
     * @return state of the recorded reversal request
     */
    @PostMapping("/{attemptId}/reversion")
    @RequirePermission(value = "engine-challenge.attempt.reverse", legacyRoles = {"PROFESSOR", "ADMIN"}, sensitive = true)
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "reverseAttempt", summary = "Reverse a settled challenge attempt",
            description = "Republishes the original closure payload as CHALLENGE_REVERSED so that "
                    + "Accounting compensates the settlement it applied. The academic state of the "
                    + "attempt and its rewards are kept: only Accounting compensates, and this call "
                    + "records the request until Accounting answers. An attempt that is still open, "
                    + "has no settled closure, or was already reversed answers 409.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Reversal requested",
                    content = @Content(schema = @Schema(implementation = AttemptReversalResponse.class))),
            @ApiResponse(responseCode = "400", description = "Missing reason", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Access denied or no cohort editing assignment (admin exempt)", content = @Content),
            @ApiResponse(responseCode = "404", description = "Attempt not found for that challenge", content = @Content),
            @ApiResponse(responseCode = "409",
                    description = "Attempt is not settled or was already reversed",
                    content = @Content)
    })
    public ResponseEntity<AttemptReversalResponse> reverse(
            @Parameter(description = "UUID of the challenge containing the attempt", required = true)
            @PathVariable UUID challengeId,
            @Parameter(description = "UUID of the settled attempt to reverse", required = true)
            @PathVariable UUID attemptId,
            @Valid @RequestBody AttemptReversalRequest request,
            Authentication authentication) {
        CurrentUser current = CurrentUser.from(authentication);
        LOGGER.info("Requesting reversal for attempt {} in challenge {} by user {} (admin: {})",
                attemptId, challengeId, current.id(), current.admin());
        AttemptReversalEntity reversal = reversals.reverse(
                challengeId, attemptId, request.reason(), ClosurePerformer.staff(current.id(), current.admin()),
                current.organizationId());
        LOGGER.info("Recorded reversal for attempt {} with event id {} and status {}",
                attemptId, reversal.getEventId(), reversal.getStatus());
        return ResponseEntity.ok(new AttemptReversalResponse(
                reversal.getAttemptId(), reversal.getStatus(), reversal.getReason(),
                reversal.getRequestedBy(), reversal.getRequestedByRole(), reversal.getRequestedAt()));
    }

    /**
     * Queries the latest reversal requested for a settled attempt.
     *
     * @param challengeId challenge from the route
     * @param attemptId attempt whose reversal is consulted
     * @param authentication propagated Gateway identity
     * @return 200 with the full reversal detail, or 404 when never reversed
     */
    @GetMapping("/{attemptId}/reversion")
    @RequirePermission(value = "engine-challenge.course-attempt.read", legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "getAttemptReversal", summary = "Get latest reversal of a challenge attempt",
            description = "Returns the recorded reversal request and its Accounting resolution status "
                    + "(PENDING, APPLIED, REJECTED). Returns 404 if no reversal was recorded for the attempt.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Reversal details returned",
                    content = @Content(schema = @Schema(implementation = AttemptReversalDetailResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Access denied or no cohort teaching assignment (admin exempt)", content = @Content),
            @ApiResponse(responseCode = "404", description = "Attempt or reversal not found", content = @Content)
    })
    public ResponseEntity<AttemptReversalDetailResponse> getReversal(
            @Parameter(description = "UUID of the challenge containing the attempt", required = true)
            @PathVariable UUID challengeId,
            @Parameter(description = "UUID of the settled attempt whose reversal is queried", required = true)
            @PathVariable UUID attemptId,
            Authentication authentication) {
        LOGGER.debug("Fetching latest reversal for attempt {} in challenge {}", attemptId, challengeId);
        CurrentUser current = CurrentUser.from(authentication);
        AttemptReversalEntity reversal = reversals.getLatestReversal(
                challengeId, attemptId, ClosurePerformer.staff(current.id(), current.admin()), current.organizationId());
        return ResponseEntity.ok(AttemptReversalDetailResponse.from(reversal));
    }
}
