package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDeliveryRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDeliveryResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptDeliveryRejection;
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

/** HTTP adapter for the retained Motor-side submission rejection route. */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/intentos")
public class AttemptDeliveryRejectionController {
    /** Ownership validation and content-type rejection. */
    private final AttemptDeliveryRejection rejection;

    /** Creates the rejection HTTP adapter.
     * @param deliveryRejection ownership and content-type check
     */
    public AttemptDeliveryRejectionController(AttemptDeliveryRejection deliveryRejection) {
        rejection = deliveryRejection;
    }

    /** Rejects submissions after validating the authenticated attempt owner.
     * @param challengeId challenge from the route
     * @param attemptId attempt to submit
     * @param request resolution body retained for contract validation
     * @param authentication propagated Gateway identity
     * @return unreachable success response retained for the existing route contract
     */
    @PostMapping("/{attemptId}/entrega")
    @RequirePermission(value = "engine-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "deliverAttempt", summary = "Deliver a challenge attempt",
            description = "Closes the authenticated student's in-progress attempt and records server timing.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Attempt delivered",
                    content = @Content(schema = @Schema(implementation = AttemptDeliveryResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden or attempt ownership mismatch", content = @Content),
            @ApiResponse(responseCode = "404", description = "Attempt, challenge or version not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Attempt cannot be delivered", content = @Content),
            @ApiResponse(responseCode = "503", description = "Correction service unavailable", content = @Content)
    })
    public ResponseEntity<AttemptDeliveryResponse> rejectDelivery(
            @PathVariable UUID challengeId,
            @PathVariable UUID attemptId,
            @Valid @RequestBody AttemptDeliveryRequest request,
            Authentication authentication) {
        CurrentUser current = CurrentUser.from(authentication);
        AttemptEntity attempt = rejection.reject(challengeId, attemptId, current.id(), current.organizationId());
        return ResponseEntity.ok(new AttemptDeliveryResponse(
                attempt.getId(), attempt.getStatus(), attempt.getSubmittedAt(), attempt.getResolutionDurationSeconds()));
    }
}
