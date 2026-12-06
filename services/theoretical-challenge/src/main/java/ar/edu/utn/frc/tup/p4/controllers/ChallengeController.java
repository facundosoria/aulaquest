package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.attempts.ContentExistsResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.DeactivationCheckResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.security.EngineCallerGuard;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * HU68 CA1: respaldo del motor si se perdio {@code THEORETICAL_CONTENT_PERSISTED}.
 * Mismo nombre y forma que {@code /challenges/{id}/content-exists} del G05.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.challenges}", produces = "application/json")
public class ChallengeController {

    /** Las lecturas de respaldo del motor: un servicio con el scope de correccion, como las de los intentos. */
    private static final String ENGINE_READ = "hasRole('MS') and hasAuthority('"
            + ServiceScopes.CORRECTION_REQUEST + "')";

    /** Resuelve el contenido del desafio. */
    private final AttemptService attempts;

    /** CI-78: solo el motor. */
    private final EngineCallerGuard engine;

    /** Impedimentos de la baja de un desafio teorico. */
    private final ChallengeLifecycleService lifecycle;

    /** HU112: the organization of every resource named by id. */
    private final OrganizationGuard organizations;

    /**
     * Si el desafio ya tiene contenido teorico.
     *
     * @param organizationId HU112: optional query assertion against the gateway organization context
     * @param caller      el servicio que llama
     * @param challengeId el desafio del motor
     * @return {@code {challengeId, contentExists}}
     */
    @GetMapping("/{challengeId}/content-exists")
    @PreAuthorize(ENGINE_READ)
    @RequirePermission(value = Permissions.CONTENT_READ, serviceScopes = ServiceScopes.CORRECTION_REQUEST)
    @Operation(summary = "Saber si el desafio tiene contenido (respaldo del motor)")
    @ApiResponse(responseCode = "200", description = "contentExists en false si todavia no hay contenido")
    @ApiResponse(responseCode = "403", description = "Quien llama no es el motor",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "404", description = "Falta una organización válida o no existe el contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<ContentExistsResponse> contentExists(@AuthenticationPrincipal final GatewayPrincipal caller,
                                                               @PathVariable final UUID challengeId,
                                                               @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                                                                       description = "Organización del desafío",
                                                                       schema = @Schema(type = "string", format = "uuid"))
                                                               @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        final UUID assertedOrganization = organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_CHALLENGE_CONTENT);
        // HU112: a content of another organization answers like a missing one, content_exists false.
        if (organizations.assertsAnotherOrganization(assertedOrganization, challengeId)) {
            return ResponseEntity.ok(new ContentExistsResponse(challengeId, false));
        }
        return ResponseEntity.ok(attempts.contentExists(challengeId));
    }

    /**
     * Parte B: el motor pregunta antes de archivar un desafio teorico si se puede dar de baja.
     * @param caller el servicio que llama, que tiene que ser el motor
     * @param challengeId el desafio del motor
     * @param organizationId organizacion que afirma el motor
     * @return impedimentos de la baja, sin datos del alumno
     */
    @GetMapping("/{challengeId}/deactivation-check")
    @PreAuthorize(ENGINE_READ)
    @RequirePermission(value = Permissions.CONTENT_READ, serviceScopes = ServiceScopes.CORRECTION_REQUEST)
    @Operation(summary = "Saber si el desafio teorico se puede dar de baja (respaldo del motor antes de archivar)")
    @ApiResponse(responseCode = "200", description = "allowed false con los motivos si hay intentos, correcciones o apelaciones pendientes")
    @ApiResponse(responseCode = "403", description = "Quien llama no es el motor",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "404", description = "Falta una organización válida o el desafío es de otra organización",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<DeactivationCheckResponse> engineDeactivationCheck(
            @AuthenticationPrincipal final GatewayPrincipal caller,
            @PathVariable final UUID challengeId,
            @Parameter(name = OrganizationGuard.ORGANIZATION_PARAM, required = false,
                    description = "Organización del desafío",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestParam(name = OrganizationGuard.ORGANIZATION_PARAM, required = false)
            final String organizationId) {
        engine.requireEngine(caller);
        final UUID assertedOrganization = organizations.requireOrganization(caller, organizationId,
                OrganizationGuard.NO_CHALLENGE_CONTENT);
        if (organizations.assertsAnotherOrganization(assertedOrganization, challengeId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, OrganizationGuard.NO_CHALLENGE_CONTENT);
        }
        return ResponseEntity.ok(lifecycle.checkForEngine(challengeId));
    }
}
