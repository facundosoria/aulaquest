package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.contents.ChallengeHistoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPointsImpactResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.DeactivationCheckResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.RestoreContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.UpdateContentPointsRequest;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.ChallengeHistoryService;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ContentPointsEditor;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Lectura del historial y operaciones sobre versiones del cuestionario del curso. */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.paths.contents}")
@RequiredArgsConstructor
public class ChallengeHistoryController {
    /** Historial persistido. */
    private final ChallengeHistoryService historyService;
    /** Composicion con las validaciones y copias existentes. */
    private final ContentComposer composer;
    /** Estimacion que comparte el filtro del recalculo. */
    private final ContentPointsEditor points;
    /** Reglas previas a la baja. */
    private final ChallengeLifecycleService lifecycle;
    /** HU112: el desafio y los contenidos nombrados tienen que ser de la organizacion de quien llama. */
    private final OrganizationGuard organizations;

    /**
     * Lee los cambios del cuestionario.
     * @param user identidad del gateway
     * @param challengeId desafio
     * @return historial
     */
    @GetMapping("/by-challenge/{challengeId}/history")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    @Operation(summary = "Leer el historial del cuestionario del curso")
    public List<ChallengeHistoryResponse> history(@AuthenticationPrincipal final GatewayPrincipal user,
                                                 @PathVariable final UUID challengeId) {
        organizations.requireAssertedChallenge(organizations.callerOrganization(user), challengeId);
        return historyService.read(user.id(), challengeId);
    }

    /**
     * Restaura creando una version nueva.
     * @param user escritor
     * @param challengeId desafio
     * @param request origen
     * @return version nueva
     */
    @PostMapping("/by-challenge/{challengeId}/restore")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    @Operation(summary = "Restaurar una version sin modificar las entregas anteriores")
    public ComposedContentResponse restore(@AuthenticationPrincipal final GatewayPrincipal user,
                                          @PathVariable final UUID challengeId,
                                          @Valid @RequestBody final RestoreContentRequest request) {
        final UUID organizationId = organizations.callerOrganization(user);
        organizations.requireAssertedChallenge(organizationId, challengeId);
        organizations.requireContent(user, request.contentId());
        return composer.restore(organizationId, user.id(), challengeId, request.contentId(), request.historyId());
    }

    /**
     * Estima entregas afectadas por una nueva ponderacion.
     * @param user escritor
     * @param contentId version
     * @param request puntajes nuevos
     * @return cantidad a recalcular
     */
    @PostMapping("/{contentId}/points/impact")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    @Operation(summary = "Estimar el impacto de un cambio de puntajes sin guardarlo")
    public ContentPointsImpactResponse impact(@AuthenticationPrincipal final GatewayPrincipal user,
                                             @PathVariable final UUID contentId,
                                             @Valid @RequestBody final UpdateContentPointsRequest request) {
        organizations.requireContent(user, contentId);
        return points.impact(user.id(), contentId, request);
    }

    /**
     * Comprueba impedimentos locales a la baja del Motor.
     * @param user escritor o administrador
     * @param challengeId desafio
     * @return impedimentos y conteos
     */
    @GetMapping("/by-challenge/{challengeId}/deactivation-check")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    @Operation(summary = "Consultar si quedan intentos, correcciones o apelaciones antes de dar de baja")
    public DeactivationCheckResponse deactivationCheck(@AuthenticationPrincipal final GatewayPrincipal user,
                                                     @PathVariable final UUID challengeId) {
        organizations.requireAssertedChallenge(organizations.callerOrganization(user), challengeId);
        return lifecycle.check(user.id(), challengeId);
    }
}
