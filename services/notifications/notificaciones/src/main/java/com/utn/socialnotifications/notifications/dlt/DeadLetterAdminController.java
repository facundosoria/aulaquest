package com.utn.socialnotifications.notifications.dlt;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative endpoints for Dead Letter Topic (DLT) observability and event replay.
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/dlt")
@RequirePermission(value = "notifications.dead-letter.manage", legacyRoles = {"ADMIN"})
@Tag(name = "Dead Letter Administration", description = "Observability and reprocessing of dead letter events.")
public class DeadLetterAdminController {

    /** Documented status of a successful call. */
    private static final String OK = "200";

    /** Documented status of a refused call. */
    private static final String FORBIDDEN = "403";

    /** Documented reason of a refused call. */
    private static final String FORBIDDEN_DESCRIPTION = "Forbidden: caller lacks ADMIN role.";

    /** DLT audit and replay operations. */
    private final DeadLetterAuditService auditService;

    /**
     * Creates the admin controller.
     *
     * @param service DLT audit service.
     */
    public DeadLetterAdminController(final DeadLetterAuditService service) {
        this.auditService = service;
    }

    /**
     * Lists dead letter events with optional filters.
     *
     * @param topic optional Kafka topic filter.
     * @param fatal optional filter for fatal poison pills.
     * @param reprocessed optional filter for reprocessed status.
     * @return list of matching dead letter events.
     */
    @GetMapping("/events")
    @Operation(summary = "List dead letter events",
            description = "Lists dead letter events captured during consumer failures with filtering options.")
    @ApiResponses({
            @ApiResponse(responseCode = OK, description = "Events listed successfully."),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION)
    })
    public List<DeadLetterEventRecord> listEvents(
            @RequestParam(value = "topic", required = false) final String topic,
            @RequestParam(value = "fatal", required = false) final Boolean fatal,
            @RequestParam(value = "reprocessed", required = false) final Boolean reprocessed) {
        return auditService.listEvents(topic, fatal, reprocessed);
    }

    /**
     * Gets a summary of captured dead letter events.
     *
     * @return summary metrics.
     */
    @GetMapping("/summary")
    @Operation(summary = "Get dead letter summary",
            description = "Returns aggregate counts of dead letter events, poison pills, and replay status.")
    @ApiResponses({
            @ApiResponse(responseCode = OK, description = "Summary returned successfully."),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION)
    })
    public DeadLetterSummaryResponse summary() {
        return auditService.getSummary();
    }

    /**
     * Replays a single dead letter event back to Kafka.
     *
     * @param id dead letter record identifier.
     * @return replay execution result.
     */
    @PostMapping("/events/{id}/replay")
    @Operation(summary = "Replay dead letter event",
            description = "Dispatches the original payload of the specified dead letter event back to its source topic.")
    @ApiResponses({
            @ApiResponse(responseCode = OK, description = "Replay attempt executed."),
            @ApiResponse(responseCode = "404", description = "Event record not found."),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION)
    })
    public ResponseEntity<DeadLetterReplayResponse> replay(@PathVariable("id") final UUID id) {
        DeadLetterReplayResponse response = auditService.replay(id);
        if (!response.success() && "Record not found".equals(response.message())) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(response);
    }

    /**
     * Replays all unreprocessed dead letter events for an optional topic.
     *
     * @param topic optional source topic filter.
     * @return list of replay execution results.
     */
    @PostMapping("/replay-all")
    @Operation(summary = "Replay all pending dead letter events",
            description = "Dispatches all pending unreprocessed events for the given topic back to Kafka.")
    @ApiResponses({
            @ApiResponse(responseCode = OK, description = "Batch replay completed."),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION)
    })
    public List<DeadLetterReplayResponse> replayAll(
            @RequestParam(value = "topic", required = false) final String topic) {
        return auditService.replayAll(topic);
    }
}
