package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDetailDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHistoryQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPeriodQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionMonitorQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST controller of the ingestion monitor over an explicit period (V155).
 * Thin layer: delegates to {@link IngestionMonitorQuery}. The freshness and
 * latest-events endpoints of {@link IngestionReportController} stay as they
 * were for the screens that read them.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports/ingestion", "/api/reports/ingestion"})
@RequiredArgsConstructor
@Tag(name = "Ingestion", description = "Monitor de ingesta y frescura por tema")
public class IngestionMonitorController {

    /** Response code of a successful read. */
    private static final String OK = "200";

    /** Response code of a period, filter or page the service rejects. */
    private static final String BAD_REQUEST = "400";

    /** Response code of a caller without backoffice.ingestion.read. */
    private static final String FORBIDDEN = "403";

    /** Permission note shared by the descriptions of every route. */
    private static final String PERMISSION_NOTE = "Permiso: backoffice.ingestion.read (ADMIN en modo legacy).";

    /** Description of {@value #FORBIDDEN}. */
    private static final String FORBIDDEN_DESCRIPTION = "Sin el permiso backoffice.ingestion.read (rol ADMIN en modo legacy)";

    /** Description of {@value #BAD_REQUEST} on the lists. */
    private static final String INVALID_FILTER = "Filtro, pagina o periodo invalido";

    /** Read side of the monitor. */
    private final IngestionMonitorQuery ingestionMonitorQuery;

    /**
     * Summary and per-source state over a period.
     *
     * @param query period; the last 24 hours when omitted
     * @return the overview
     */
    @Operation(
            summary = "Estado de la ingesta en un periodo",
            description = "Devuelve todas las fuentes conocidas (aunque esten apagadas) con su estado en el "
                    + "periodo [from, to): DISABLED (flag apagado o sin tipos acordados), DISCONNECTED (sin "
                    + "listener, detenido o sin particiones en esta instancia), FAILING (fallos sin recuperar), "
                    + "ACTIVE (eventos aceptados) o IDLE (sin eventos). Los conteos del periodo salen de las "
                    + "filas del periodo; los total_* son acumulados. error_rate = fallos / (procesados + "
                    + "fallos) del periodo, null sin registros. Sin from/to: ultimas 24 h; maximo 31 dias. "
                    + "Una cuenta de organizacion solo ve los conteos de su organizacion, como en "
                    + "/health/freshness (el estado del listener es el de la instancia); sin organizacion "
                    + "son los de toda la plataforma. "
                    + PERMISSION_NOTE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Estado del periodo"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Periodo invertido o mayor a 31 dias"),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION)
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.INGESTION_READ, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/overview")
    public IngestionOverviewDto overview(@Valid @ParameterObject IngestionPeriodQueryDto query) {
        return ingestionMonitorQuery.overview(query);
    }

    /**
     * Failures of a period, newest first.
     *
     * @param query filters, period and page
     * @return the page of failures
     */
    @Operation(
            summary = "Fallos de ingesta",
            description = "Registros que un consumidor no pudo ingerir desde V155 (DLT o reintentos agotados), "
                    + "del mas nuevo al mas viejo, filtrables por tema, estado, etapa, tipo y texto. No "
                    + "incluyen el payload. Una cuenta de organizacion solo ve los fallos de su organizacion; "
                    + "los que no se pudieron atribuir a una organizacion solo los ve la plataforma. "
                    + "Sin from/to: ultimas 24 h; maximo 31 dias. "
                    + PERMISSION_NOTE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Pagina de fallos"),
            @ApiResponse(responseCode = BAD_REQUEST, description = INVALID_FILTER),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION)
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.INGESTION_READ, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/failures")
    public IngestionPageDto<IngestionFailureDto> failures(@Valid @ParameterObject IngestionFailureQueryDto query) {
        return ingestionMonitorQuery.failures(query);
    }

    /**
     * Accepted events of a period.
     *
     * @param query filters, period, order and page
     * @return the page of events
     */
    @Operation(
            summary = "Historial de eventos aceptados",
            description = "Eventos aceptados del periodo, por fecha de recepcion, filtrables por tema, tipo y "
                    + "texto (eventId o producer). Una cuenta de organizacion solo ve los eventos de su "
                    + "organizacion. Sin from/to: ultimas 24 h; maximo 31 dias. "
                    + PERMISSION_NOTE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Pagina de eventos"),
            @ApiResponse(responseCode = BAD_REQUEST, description = INVALID_FILTER),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION)
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.INGESTION_READ, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/history")
    public IngestionPageDto<IngestedEventDto> history(@Valid @ParameterObject IngestionHistoryQueryDto query) {
        return ingestionMonitorQuery.history(query);
    }

    /**
     * One accepted event with its earlier failures.
     *
     * @param id row of the event
     * @return the event and its trace
     */
    @Operation(
            summary = "Detalle de un evento aceptado",
            description = "El evento (sin payload) y los fallos previos del mismo eventId y tema. "
                    + "Un evento de otra organizacion responde 404, igual que uno inexistente. "
                    + PERMISSION_NOTE)
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Evento y su traza"),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION),
            @ApiResponse(responseCode = "404", description = "No existe el evento o es de otra organizacion")
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.INGESTION_READ, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/history/{id}")
    public IngestedEventDetailDto event(@PathVariable UUID id) {
        return ingestionMonitorQuery.event(id);
    }
}
