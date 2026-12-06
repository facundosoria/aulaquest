package ar.edu.utn.frc.tup.p4.community.stats.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.UserParticipationResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.UserParticipationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the participation of a user in a cohort community.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Stats", description = "Indicadores agregados de actividad de una cohorte")
@SuppressWarnings("PMD.CommentSize")
public class UserParticipationController {

    /** Participation service. */
    private final UserParticipationService participationService;

    /**
     * Constructs the controller.
     *
     * @param pParticipationService participation service
     */
    public UserParticipationController(final UserParticipationService pParticipationService) {
        this.participationService = pParticipationService;
    }

    /**
     * Reads the participation of a user: staff for anyone, any member for themselves.
     *
     * @param cohortId cohort to measure
     * @param userId user to measure
     * @param principal authenticated user principal
     * @return the participation counters
     */
    @GetMapping("/cohorts/{cohortId}/users/{userId}/participation")
    @RequirePermission(value = "community.cohort.read")
    @Operation(summary = "Leer la participacion de un usuario en la cohorte (staff, o la propia)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contadores sobre contenido visible, con ceros reales"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Sin permiso para leer a otro usuario"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada")
    })
    public ResponseEntity<UserParticipationResponse> participation(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID userId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(participationService.forUser(cohortId, userId, principal));
    }

    /**
     * Reads the participation of the caller.
     *
     * @param cohortId cohort to measure
     * @param principal authenticated user principal
     * @return the participation counters of the caller
     */
    @GetMapping("/cohorts/{cohortId}/me/participation")
    @RequirePermission(value = "community.cohort.read")
    @Operation(summary = "Leer mi participacion en la cohorte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contadores sobre contenido visible, con ceros reales"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "No es miembro de la cohorte"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada")
    })
    public ResponseEntity<UserParticipationResponse> myParticipation(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @PathVariable final UUID cohortId) {
        return ResponseEntity.ok(participationService.forCaller(cohortId, principal));
    }
}
