package ar.edu.utn.frc.tup.p4.outbox.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.outbox.service.FailedOutboxEventsQuery;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.FailedEventPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller providing administrative inspection and maintenance capabilities for outbox events.
 *
 * <p>All endpoints exposed under this controller are secured and require the {@code ADMIN} role.
 *
 * <p>Provided administrative capabilities:
 * <ul>
 *   <li><b>GET /admin/outbox/failed:</b> Paginated query of outbox events that cannot reach Kafka or
 *       have no active publisher: legacy {@code FAILED} rows, pending rows still failing past the retry
 *       alert threshold, and {@code PUBLISHING} rows whose claim outlived the stale-claim threshold.</li>
 *   <li><b>POST /admin/outbox/purge:</b> On-demand execution of the terminal outbox purge workflow,
 *       allowing authorized operators to trigger maintenance and override retention thresholds or batch limits.</li>
 * </ul>
 *
 * @see FailedOutboxEventsQuery
 * @see OutboxPurgeService
 * @see OutboxPurgeRequest
 * @see OutboxPurgeResponse
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/outbox")
@RequiredArgsConstructor
@Tag(name = "Outbox Administration", description = "Endpoints for outbox event management and failure monitoring")
@SuppressWarnings("PMD.CommentSize")
public class OutboxAdminController {

    /** Default page size applied when pagination parameters are not explicitly provided. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Use case for querying permanently failed outbox events. */
    private final FailedOutboxEventsQuery failedOutboxEventsQuery;

    /** Use case orchestrating chunked terminal outbox event purging. */
    private final OutboxPurgeService outboxPurgeService;

    /**
     * Retrieves a paginated list of outbox events that cannot reach Kafka or have no active publisher
     * (legacy failures, stuck pending rows, and stale publishing claims).
     *
     * <p>Requires {@code ADMIN} authority. Defaults to sorting by creation timestamp descending.
     *
     * @param pageable pagination parameters (page, size, and sorting direction)
     * @param authentication administrator, whose organization scopes the events
     * @return 200 OK with a page of failed event summaries
     */
    @GetMapping("/failed")
    @RequirePermission(value = "engine-challenge.outbox.read", legacyRoles = {"ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            summary = "Consultar eventos fallidos del outbox",
            description = "Endpoint administrativo para consultar eventos que no se pueden publicar en Kafka: "
                    + "los FAILED de versiones anteriores, los PENDING que siguen fallando desde el intento "
                    + "de alerta (10) y los PUBLISHING cuyo reclamo supero el umbral de reclamo vencido. "
                    + "Los PENDING y los PUBLISHING vencidos se siguen reintentando.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Listado de eventos fallidos obtenido exitosamente"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Acceso denegado, se requiere rol ADMIN")
    })
    public ResponseEntity<FailedEventPageResponse> getFailedEvents(
            @PageableDefault(size = DEFAULT_PAGE_SIZE, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable, Authentication authentication) {
        // Query the page of permanently failed events and map to DTO response
        return ResponseEntity.ok(FailedEventPageResponse.of(failedOutboxEventsQuery.findFailedEvents(
                CurrentUser.from(authentication).organizationId(), pageable)));
    }

    /**
     * Triggers an on-demand administrative purge of terminal outbox events.
     *
     * <p>Requires {@code ADMIN} authority. Allows operators to prune terminal events (PUBLISHED, CANCELLED)
     * older than a specified retention window in safe, chunked transactions.
     *
     * <p>Setting {@code retention_days} to 0 is supported to immediately purge all terminal events.
     * If the request body is omitted, system-configured default settings are applied.
     *
     * @param request optional request body specifying retention days override and max batch limit
     * @param authentication administrator; only their organization's events are purged
     * @return 200 OK with execution summary including deleted count, batches processed, and duration
     */
    @PostMapping("/purge")
    @RequirePermission(value = "engine-challenge.outbox.purge", legacyRoles = {"ADMIN"}, sensitive = true)
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            summary = "Ejecutar purga manual de eventos terminales de outbox",
            description = "Endpoint administrativo para eliminar en lotes los eventos del outbox "
                    + "que ya fueron publicados o cancelados y superan la ventana de retencion.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Purga de outbox ejecutada exitosamente"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Acceso denegado, se requiere rol ADMIN")
    })
    public ResponseEntity<OutboxPurgeResponse> purgeOutbox(
            @Valid @RequestBody(required = false) OutboxPurgeRequest request, Authentication authentication) {
        // Extract optional retention days and batch limit overrides if request body was supplied
        Integer retentionDays = request != null ? request.retentionDays() : null;
        Integer maxBatches = request != null ? request.maxBatches() : null;

        // Delegate execution to the purge service and return execution summary
        return ResponseEntity.ok(outboxPurgeService.purge(
                retentionDays, maxBatches, CurrentUser.from(authentication).organizationId()));
    }
}
