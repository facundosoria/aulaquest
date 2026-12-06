package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Read-only preflight a trusted peer microservice uses before creating a
 * practical challenge. It answers whether the authenticated professor has a
 * complete Git authoring identity in Users, without returning the identity and
 * without touching the database, the Git provider or the Motor service.
 */
@RestController
@RequestMapping("${app.api.private-path}/internal/professors")
@RequiredArgsConstructor
public class ProfessorGitEligibilityController {

    /** Resolver of the professor identity owned by the workspace module. */
    private final ProfessorIdentityProvider professorIdentities;

    /**
     * Confirms the professor has an active Git account and a usable author email.
     * @param professorId the authenticated professor id
     * @return 204 No Content when the identity is complete
     */
    @Operation(
            summary = "Check professor Git authoring eligibility",
            description = "Read-only preflight consumed by trusted microservices. Answers 204 when the "
                    + "professor has an active Git account and a complete author email, 422 when the account "
                    + "is missing or incomplete and 503 when Users cannot resolve the identity. Requires the "
                    + "MS role and never returns the identity.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "The professor can author practical challenges"),
            @ApiResponse(responseCode = "400", description = "The professor id is not a UUID"),
            @ApiResponse(responseCode = "422", description = "The professor has no complete Git identity"),
            @ApiResponse(responseCode = "503", description = "The professor identity could not be resolved")
    })
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.git-authoring-eligibility.read')")
    @RequirePermission(value = "practical-challenge.git-authorization.read",
            serviceScopes = {"practical-challenge.git-authoring-eligibility.read"})
    @GetMapping("/{professor_id}/git-authoring-eligibility")
    public ResponseEntity<Void> eligibility(@PathVariable("professor_id") UUID professorId) {
        professorIdentities.professorIdentityFor(professorId.toString());
        return ResponseEntity.noContent().build();
    }
}
