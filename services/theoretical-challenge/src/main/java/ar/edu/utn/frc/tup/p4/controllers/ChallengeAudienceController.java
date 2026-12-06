package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeAudienceResponse;
import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeEligibilityBatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeEligibilityBatchResponse;
import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeEligibilityItem;
import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeEligibilityResponse;
import ar.edu.utn.frc.tup.p4.dtos.audience.UpdateChallengeAudienceRequest;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.ChallengeAudienceService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: a quien se restringe un desafio, y si un alumno puede abrirlo.
 *
 * <p>Las rutas cuelgan de {@code app.paths.contents}, como el historial del cuestionario: el desafio se nombra por
 * {@code /by-challenge/{challengeId}}. El profesor escritor edita. Leer pide el permiso {@code CONTENT_READ}
 * (hoy {@code legacyRoles = PROFESSOR}): si el gestor y el administrador deben poder leerla es una decision
 * pendiente. El
 * alumno consulta su elegibilidad; el arranque del intento la aplica por su cuenta.</p>
 */
@RestController
@RequestMapping("${app.paths.contents}")
@RequiredArgsConstructor
public class ChallengeAudienceController {

    /** La audiencia y su edicion. */
    private final ChallengeAudienceService audiences;

    /** HU112: el desafio tiene que ser de la organizacion de quien llama. */
    private final OrganizationGuard organizations;

    /**
     * Lee la audiencia del desafio.
     *
     * @param user       quien consulta
     * @param challengeId el desafio
     * @return la audiencia y su auditoria
     */
    @GetMapping("/by-challenge/{challengeId}/audience")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_READ,
            legacyRoles = Permissions.PROFESSOR)
    @Operation(summary = "Leer la audiencia del desafio (para todos o restringida a grupos y alumnos)")
    public ChallengeAudienceResponse audience(@AuthenticationPrincipal final GatewayPrincipal user,
                                              @PathVariable final UUID challengeId) {
        organizations.requireAssertedChallenge(organizations.callerOrganization(user), challengeId);
        return audiences.read(user.id(), challengeId);
    }

    /**
     * Reemplaza la audiencia completa. El modo ALL la deja para todos; RESTRICTED exige al menos un grupo o alumno.
     *
     * @param user       el profesor escritor
     * @param challengeId el desafio
     * @param request    el modo, y los grupos y alumnos de la nueva audiencia
     * @return la audiencia resultante
     */
    @PutMapping("/by-challenge/{challengeId}/audience")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE, legacyRoles = Permissions.PROFESSOR)
    @Operation(summary = "Reemplazar la audiencia del desafio",
            description = "Reemplaza el conjunto completo. Los grupos y alumnos se validan contra la cohorte del desafio "
                    + "en Cursos. No afecta los intentos ya abiertos.")
    public ChallengeAudienceResponse replace(@AuthenticationPrincipal final GatewayPrincipal user,
                                             @PathVariable final UUID challengeId,
                                             @Valid @RequestBody final UpdateChallengeAudienceRequest request) {
        organizations.requireAssertedChallenge(organizations.callerOrganization(user), challengeId);
        return audiences.replace(user.id(), challengeId, request.mode(), request.groups(), request.students());
    }

    /**
     * Si el alumno puede abrir el desafio.
     *
     * @param user       el alumno del token
     * @param challengeId el desafio
     * @return elegible, o fuera de la audiencia con su motivo
     */
    @GetMapping("/by-challenge/{challengeId}/eligibility")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_READ, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Consultar si el alumno puede abrir el desafio")
    public ChallengeEligibilityResponse eligibility(@AuthenticationPrincipal final GatewayPrincipal user,
                                                    @PathVariable final UUID challengeId) {
        organizations.requireAssertedChallenge(organizations.callerOrganization(user), challengeId);
        return audiences.eligibility(user.id(), challengeId);
    }

    /**
     * La elegibilidad del alumno en varios desafios a la vez. Un desafio inexistente o de otra organizacion responde
     * {@code eligible=false} sin motivo, igual que un desafio que no existe para nadie.
     *
     * @param user    el alumno del token
     * @param request los desafios a consultar (hasta 100)
     * @return una entrada por desafio, sin repetidos y en el orden pedido
     */
    @PostMapping("/eligibility")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_READ, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Consultar en lote si el alumno puede abrir cada desafio",
            description = "Hasta 100 ids por pedido, repetidos incluidos; los repetidos se deduplican. Un id inexistente "
                    + "o de otra organizacion responde eligible=false sin motivo.")
    public ChallengeEligibilityBatchResponse eligibilityBatch(@AuthenticationPrincipal final GatewayPrincipal user,
                                                              @Valid @RequestBody final ChallengeEligibilityBatchRequest request) {
        final List<UUID> distinct = request.challengeIds().stream().distinct().toList();
        final List<ChallengeEligibilityItem> items = audiences.eligibilityBatch(
                        organizations.callerOrganization(user), user.id(), distinct).entrySet().stream()
                .map(answer -> new ChallengeEligibilityItem(answer.getKey(), answer.getValue().eligible(),
                        answer.getValue().reason()))
                .toList();
        return new ChallengeEligibilityBatchResponse(items);
    }
}
