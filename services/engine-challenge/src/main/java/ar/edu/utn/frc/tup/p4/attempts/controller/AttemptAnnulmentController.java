package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptAnnulmentRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptAnnulmentResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAnnulment;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for professor- and administrator-requested annulments. */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/intentos")
public class AttemptAnnulmentController {
    /** Annulment use case for staff-requested closures. */
    private final AttemptAnnulment annulment;

    /** Creates the annulment HTTP adapter.
     * @param annulmentUseCase annulment use case
     */
    public AttemptAnnulmentController(AttemptAnnulment annulmentUseCase) {
        annulment = annulmentUseCase;
    }

    /** Annuls an open attempt.
     * @param challengeId challenge from the route
     * @param attemptId attempt to annul
     * @param request reason for the annulment
     * @param authentication propagated Gateway identity
     * @return state of the attempt after annulment
     */
    @PostMapping("/{attemptId}/anulacion")
    @RequirePermission(value = "engine-challenge.attempt.annul", legacyRoles = {"PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "annulAttempt", summary = "Annul a challenge attempt",
            description = "Closes an open attempt as CANCELLED and emits its closure event. It is a "
                    + "compensating move: the attempt is never deleted and the rewards already granted "
                    + "(coins, experience, used items) are kept so they can be compensated. An attempt "
                    + "that is already closed answers 409 instead of being closed twice.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Attempt annulled",
                    content = @Content(schema = @Schema(implementation = AttemptAnnulmentResponse.class))),
            @ApiResponse(responseCode = "400", description = "Missing reason", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Access denied or no cohort editing assignment (admin exempt)", content = @Content),
            @ApiResponse(responseCode = "404", description = "Attempt not found for that challenge", content = @Content),
            @ApiResponse(responseCode = "409", description = "Attempt is already closed", content = @Content)
    })
    public ResponseEntity<AttemptAnnulmentResponse> annul(
            @PathVariable UUID challengeId,
            @PathVariable UUID attemptId,
            @Valid @RequestBody AttemptAnnulmentRequest request,
            Authentication authentication) {
        CurrentUser current = CurrentUser.from(authentication);
        AttemptEntity attempt = annulment.annul(
                challengeId, attemptId, request.reason(), ClosurePerformer.staff(current.id(), current.admin()),
                current.organizationId());
        return ResponseEntity.ok(new AttemptAnnulmentResponse(
                attempt.getId(), attempt.getStatus(), attempt.getClosureReason(), attempt.getCompletedAt()));
    }
}
