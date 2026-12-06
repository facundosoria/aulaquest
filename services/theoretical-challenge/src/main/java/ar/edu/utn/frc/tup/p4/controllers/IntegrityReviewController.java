package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewPage;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.PermissionCheck;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.IntegrityReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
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

/** Endpoints privados para la revisión docente de integridad (HU115). */
@CoursesUnavailableResponse
@ApiResponse(responseCode = "404", description = "Evaluacion inexistente, ajena o de otra organizacion",
        content = @Content(schema = @Schema(implementation = ErrorApi.class)))
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.paths.corrections}/integrity")
public class IntegrityReviewController {
    /** Filtro predeterminado por alertas nuevas. */
    private static final String OPEN = "OPEN";
    /** Opción para incluir todos los estados de alerta. */
    private static final String ALL = "ALL";
    /** Política para evitar que intermediarios guarden las respuestas. */
    private static final String CACHE_CONTROL = "private, no-store";
    /** Máximo de elementos por página. */
    private static final int MAX_PAGE_SIZE = 100;
    /** Servicio de revisión y reproducción de evidencia. */
    private final IntegrityReviewService reviews;

    /** HU112 - Another organization's evaluation answers the same 404 as a missing one. */
    private final OrganizationGuard organizations;

    /** Checks organization-wide integrity audit access through authz-starter. */
    private final PermissionCheck permissionCheck;

    /**
     * Lista las evaluaciones alertadas con el filtro y la página solicitados.
     * @param principal identidad del gateway
     * @param cohortId curso opcional
     * @param challengeId filtro opcional por desafío
     * @param status OPEN o ALL
     * @param page página base cero
     * @param size cantidad por página
     * @return página privada y no almacenable
     */
    @ApiResponse(responseCode = "400", description = "Filtros o paginacion invalidos",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.INTEGRITY_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<IntegrityReviewPage> list(@AuthenticationPrincipal final GatewayPrincipal principal,
            @RequestParam(required = false) final UUID cohortId,
            @RequestParam(name = "challenge_id", required = false) final UUID challengeId,
            @RequestParam(name = "status", defaultValue = OPEN) final String status,
            @RequestParam(defaultValue = "0") final int page, @RequestParam(defaultValue = "20") final int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || !(OPEN.equals(status) || ALL.equals(status))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "los filtros de revisión de integridad no son válidos");
        }
        return ResponseEntity.ok().header("Cache-Control", CACHE_CONTROL)
                .body(reviews.list(organizations.callerOrganization(principal), principal.id(),
                        permissionCheck.holds(Permissions.INTEGRITY_AUDIT, Permissions.ADMIN),
                        cohortId, challengeId, status, PageRequest.of(page, size)));
    }

    /**
     * Devuelve la evidencia de una evaluación autorizada.
     * @param principal identidad del gateway
     * @param evaluationId evaluación solicitada
     * @return detalle privado y no almacenable
     */
    @GetMapping("/{evaluationId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.INTEGRITY_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<IntegrityReviewDetail> detail(@AuthenticationPrincipal final GatewayPrincipal principal,
            @PathVariable final UUID evaluationId) {
        organizations.requireEvaluation(principal, evaluationId);
        return ResponseEntity.ok().header("Cache-Control", CACHE_CONTROL)
                .body(reviews.detail(principal.organizationId(), evaluationId, principal.id(),
                        permissionCheck.holds(Permissions.INTEGRITY_AUDIT, Permissions.ADMIN)));
    }
}
