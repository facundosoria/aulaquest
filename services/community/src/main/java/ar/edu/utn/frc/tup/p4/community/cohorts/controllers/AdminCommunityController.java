package ar.edu.utn.frc.tup.p4.community.cohorts.controllers;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityDetailResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminReprovisionRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminUpdateCommunityStatusRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.AdminCommunityService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for platform administrators to manage cohort communities.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/admin/communities")
@Tag(name = "Admin Communities", description = "Endpoints para la gestion administrativa de comunidades de cohorte")
@PreAuthorize("hasRole('ADMIN')")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class AdminCommunityController {

    /** Admin community service. */
    private final AdminCommunityService service;

    /**
     * Constructs the controller with domain service.
     *
     * @param pService admin community service
     */
    public AdminCommunityController(final AdminCommunityService pService) {
        this.service = pService;
    }

    /**
     * Lists cohort communities for the administrator's organization with pagination and activity counters.
     *
     * @param request pagination, search, status and organization filters
     * @param principal gateway caller identity
     * @return page of community summaries
     */
    @GetMapping
    @Operation(summary = "Listar comunidades de la organizacion con contadores de actividad")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pagina de comunidades administradas"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permisos de administrador"),
            @ApiResponse(responseCode = "422", description = "Parametros de consulta invalidos")
    })
    public ResponseEntity<AdminCommunityPageResponse> list(
            @Valid @ParameterObject final AdminCommunityListRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.list(request, principal));
    }

    /**
     * Retrieves full administrative details, metrics and visual indicators of a cohort community.
     *
     * @param cohortId unique identifier of the cohort
     * @param principal gateway caller identity
     * @return detailed community view
     */
    @GetMapping("/{cohortId}")
    @Operation(summary = "Obtener el detalle administrativo completo de una comunidad de cohorte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Detalle y metricas de la comunidad"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permisos de administrador"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada o de otra organizacion"),
            @ApiResponse(responseCode = "503", description = "tpi-course no disponible")
    })
    public ResponseEntity<AdminCommunityDetailResponse> get(
            @PathVariable final UUID cohortId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.get(cohortId, principal));
    }

    /**
     * Updates the status of a cohort community (archive to READ_ONLY or reactivate to ACTIVE).
     *
     * @param cohortId unique identifier of the cohort
     * @param request target status and mandatory justification
     * @param principal gateway caller identity
     * @return updated community detail
     */
    @PatchMapping("/{cohortId}/status")
    @Operation(summary = "Archivar o reactivar una comunidad de cohorte con auditoria")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Estado de comunidad actualizado"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permisos de administrador"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada o de otra organizacion"),
            @ApiResponse(responseCode = "409", description = "La comunidad ya se encuentra en el estado solicitado"),
            @ApiResponse(responseCode = "422", description = "Cuerpo de la peticion invalido"),
            @ApiResponse(responseCode = "503", description = "tpi-course no disponible")
    })
    public ResponseEntity<AdminCommunityDetailResponse> updateStatus(
            @PathVariable final UUID cohortId,
            @Valid @RequestBody final AdminUpdateCommunityStatusRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.updateStatus(cohortId, request, principal));
    }

    /**
     * Reprovisions or synchronizes a cohort community with fresh metadata from tpi-course.
     *
     * @param cohortId unique identifier of the cohort
     * @param request optional reprovisioning reason
     * @param principal gateway caller identity
     * @return updated community detail
     */
    @PostMapping("/{cohortId}/reprovision")
    @Operation(summary = "Reprovisionar o sincronizar una comunidad de cohorte desde courses")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Comunidad reprovisionada y sincronizada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permisos de administrador"),
            @ApiResponse(responseCode = "404", description = "Cohorte desconocida o de otra organizacion"),
            @ApiResponse(responseCode = "503", description = "tpi-course no disponible")
    })
    public ResponseEntity<AdminCommunityDetailResponse> reprovision(
            @PathVariable final UUID cohortId,
            @Valid @RequestBody(required = false) final AdminReprovisionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final AdminReprovisionRequest effectiveRequest = request != null ? request : new AdminReprovisionRequest(null);
        return ResponseEntity.ok(service.reprovision(cohortId, effectiveRequest, principal));
    }
}
