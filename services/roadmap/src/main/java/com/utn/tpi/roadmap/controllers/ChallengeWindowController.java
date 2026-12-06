package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.RoadmapServiceScopes;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.common.security.ServiceIdentity;
import com.utn.tpi.roadmap.dtos.ChallengeWindowResponse;
import com.utn.tpi.roadmap.services.ChallengeWindowService;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Endpoint M2M de consulta de ventana de fechas por desafío y cohorte (#269).
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Restrictions", description = "Ventana de fechas y restricciones de desafíos")
public class ChallengeWindowController {

    /** Servicio de resolución de ventana de fechas. */
    private final ChallengeWindowService windowService;

    /** Ownership compartido de personas sobre la cohorte. */
    private final CohortOwnershipGuard cohortOwnership;

    /** Permission check for human staff callers. */
    private final RoadmapAuthorizationService authorization;

    /**
     * Consulta la ventana de apertura y cierre de un desafío en una cohorte.
     * @param courseCohortId identificador de la cohorte
     * @param challengeId identificador del desafío
     * @param nodeId nodo del desafío para desambiguar si está en varios
     * @param authentication identidad que dejó el filtro del Gateway
     * @return ventana resuelta con from inclusivo y until exclusivo
     */
    @GetMapping("/courses/{courseCohortId}/challenges/{challengeId}/window")
    @RequirePermission(value = "roadmap.challenge-window.read",
            legacyRoles = {Roles.ADMIN, Roles.COURSE_PROFESSOR},
            serviceScopes = RoadmapServiceScopes.RESTRICTIONS_READ)
    @Operation(summary = "Consultar ventana de fechas de un desafío en una cohorte",
            description = "Devuelve la ventana temporal resuelta (from inclusivo y until exclusivo) "
                    + "para un desafío en una cohorte escolar. until indica el momento a partir del cual "
                    + "nadie de la cohorte puede iniciar un nuevo intento; es null si no hay un cierre "
                    + "global. Las condiciones por comisión se evalúan por alumno en el gate. Con node_id "
                    + "se desambigua cuando el desafío está vinculado a más de un nodo de la cohorte.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ventana resuelta",
                content = @Content(schema = @Schema(implementation = ChallengeWindowResponse.class))),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Scope o rol insuficiente", content = @Content),
        @ApiResponse(responseCode = "404", description = "El desafío o el nodo pedido no pertenece a la cohorte",
                content = @Content)
    })
    public ChallengeWindowResponse getChallengeWindow(
            @PathVariable("courseCohortId") UUID courseCohortId,
            @PathVariable("challengeId") UUID challengeId,
            @RequestParam(name = "node_id", required = false) UUID nodeId,
            Authentication authentication) {
        if (authentication.getPrincipal() instanceof ServiceIdentity) {
            return windowService.resolveWindow(courseCohortId, challengeId, nodeId);
        }
        authorization.requireChallengeWindowRead();
        cohortOwnership.requireProfessorOwner(courseCohortId, authentication);
        return windowService.resolveWindow(courseCohortId, challengeId, nodeId);
    }

}
