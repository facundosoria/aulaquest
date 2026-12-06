package ar.edu.utn.frc.tup.p4.community.moderation.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.CreateReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ResolveReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportModerationService;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for reporting content inside a cohort and for the moderation
 * tray that lists and resolves those reports.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Moderation", description = "Endpoints de reportes y moderacion de contenido")
@SuppressWarnings("PMD.CommentSize")
public class ReportController {

    /** Content report creation service. */
    private final ReportService reportService;

    /** Moderation tray service. */
    private final ReportModerationService reportModerationService;

    /**
     * Constructs the controller with its domain services.
     *
     * @param pReportService content report creation service
     * @param pReportModerationService moderation tray service
     */
    public ReportController(final ReportService pReportService,
                            final ReportModerationService pReportModerationService) {
        this.reportService = pReportService;
        this.reportModerationService = pReportModerationService;
    }

    /**
     * Reports a piece of content (question, answer or comment) of a cohort.
     *
     * @param cohortId identifier of the cohort the content belongs to
     * @param request report submission payload
     * @param principal authenticated user principal
     * @return the created report in PENDING state
     */
    @PostMapping("/cohorts/{cohortId}/reports")
    @RequirePermission(value = "community.report.write")
    @Operation(summary = "Reportar contenido de una cohorte")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Reporte creado en estado PENDING"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Sin membresia en la cohorte"),
            @ApiResponse(responseCode = "404", description = "Comunidad o contenido no encontrado"),
            @ApiResponse(responseCode = "409", description = "Reporte duplicado o comunidad de solo lectura"),
            @ApiResponse(responseCode = "422", description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ReportResponse> createReport(
            @PathVariable final UUID cohortId,
            @Valid @RequestBody final CreateReportRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final ReportResponse response = reportService.createReport(cohortId, request, UserIdentity.from(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Lists one page of the reports of a cohort in a given status, newest first.
     *
     * @param cohortId identifier of the cohort whose reports are listed
     * @param request status filter and pagination parameters
     * @param principal authenticated user principal
     * @return the page of reports with a summary of each reported content
     */
    @GetMapping("/cohorts/{cohortId}/reports")
    @RequirePermission(value = "community.report.read")
    @Operation(summary = "Listar la bandeja de reportes de una cohorte por estado")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pagina de reportes con el total del estado"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para gestionar reportes"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada"),
            @ApiResponse(responseCode = "422", description = "Parametros invalidos")
    })
    public ResponseEntity<ReportPageResponse> listReports(
            @PathVariable final UUID cohortId,
            @Valid @ParameterObject final ReportListRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(reportModerationService.list(cohortId, request, principal));
    }

    /**
     * Resolves a pending report as RESOLVED or DISMISSED.
     *
     * @param reportId identifier of the report to resolve
     * @param request resolution status and mandatory notes
     * @param principal authenticated user principal
     * @return the resolved report as shown by the tray
     */
    @PatchMapping("/reports/{reportId}")
    @RequirePermission(value = "community.report.resolve")
    @Operation(summary = "Resolver un reporte como RESOLVED o DISMISSED")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reporte resuelto con moderador, fecha y notas"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para gestionar reportes"),
            @ApiResponse(responseCode = "404", description = "Reporte no encontrado"),
            @ApiResponse(responseCode = "409", description = "El reporte ya fue resuelto o la comunidad es de solo lectura"),
            @ApiResponse(responseCode = "422", description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ReportItemResponse> resolveReport(
            @PathVariable final UUID reportId,
            @Valid @RequestBody final ResolveReportRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(reportModerationService.resolve(reportId, request, principal));
    }
}
