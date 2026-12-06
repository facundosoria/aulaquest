package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestedEventQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.List;

/**
 * REST controller of the ingestion monitor (S7, HU08/HU10).
 * Thin layer: delegates to the read ports and returns plain JSON arrays.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "Ingestion", description = "Ingestion and freshness monitor by source team")
public class IngestionReportController {

    /** Default size of the latest-events page. */
    private static final String DEFAULT_EVENTS_LIMIT = "50";

    /** Page asked for when the caller sends none: the newest events. */
    private static final String DEFAULT_EVENTS_PAGE = "0";

    /** Read port for the per-team counters and freshness. */
    private final IngestionStatsQuery ingestionStatsQuery;

    /** Read port for the latest accepted events. */
    private final IngestedEventQuery ingestedEventQuery;

    /**
     * Lists the counters and freshness of every source team.
     * @return one entry per source team, sorted by team
     */
    @Operation(
            summary = "Freshness and counters by source team",
            description = "Returns each source team's latest event, processed, duplicate, and DLT counts, "
                    + "accepted-event totals for the last hour, the DLT error ratio (excluding duplicates), and "
                    + "health_status: STALE when overdue, DEGRADED when error_ratio exceeds 0.05, otherwise "
                    + "HEALTHY. PAR-23 defaults to 15 minutes. "
                    + "An organization caller only gets the numbers of its own organization (every source "
                    + "team is listed, with zero events and no last event while the organization has none; "
                    + "duplicates_discarded is always 0 because redeliveries are not counted per organization). "
                    + "The platform gets the platform-wide counters.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Freshness by source team",
                    content = @Content(
                            array = @ArraySchema(schema = @Schema(implementation = SourceIngestionStatsDto.class)))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - caller lacks the ADMIN role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.INGESTION_READ, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/health/freshness")
    public List<SourceIngestionStatsDto> findFreshness() {
        return ingestionStatsQuery.findAllSourceStats();
    }

    /**
     * Lists the latest accepted events, newest first.
     * For filters, totals and every page see GET /ingestion/history.
     * @param sourceTeam team to filter by; omitted returns every team
     * @param limit maximum number of events, between 1 and 200
     * @param page zero-based page of {@code limit} events, between 0 and 1000
     * @return the events
     */
    @Operation(
            summary = "Latest ingested events",
            description = "Returns the latest accepted events, newest first, optionally filtered by source team. "
                    + "Ask page=1, 2... for the older ones: a page shorter than limit is the last. "
                    + "For filters by period, event type or organization, totals and sorting use "
                    + "GET /reports/ingestion/history. "
                    + "An organization caller only receives the events of its organization.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Latest accepted events"),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - limit is outside 1 to 200 or page outside 0 to 1000",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - caller lacks the ADMIN role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.INGESTION_READ, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/ingestion/events")
    public List<IngestedEventDto> findLatestEvents(
            @Parameter(description = "Source team filter; omit to return all teams", example = "T03")
            @RequestParam(value = "sourceTeam", required = false) String sourceTeam,
            @Parameter(description = "Maximum events to return (1 to 200)", example = "50")
            @RequestParam(value = "limit", defaultValue = DEFAULT_EVENTS_LIMIT) int limit,
            @Parameter(description = "Zero-based page of limit events; 0 is the newest (0 to 1000)", example = "0")
            @RequestParam(value = "page", defaultValue = DEFAULT_EVENTS_PAGE) int page) {
        return ingestedEventQuery.findLatestEvents(sourceTeam, limit, page);
    }
}
