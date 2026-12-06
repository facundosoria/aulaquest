package ar.edu.utn.frc.tup.p4.shared.api.outbox;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Parameters for an administrative outbox purge request.
 *
 * <p>Enables administrative callers to trigger an on-demand cleanup of terminal
 * outbox events (those in {@code PUBLISHED} or {@code CANCELLED} status) that have
 * aged beyond an eligible retention threshold. Both parameters are optional and
 * default to configured system defaults if null or omitted.</p>
 *
 * @param retentionDays optional custom retention days to retain terminal events before deletion.
 *                      Must be non-negative and within {@value #MAX_RETENTION_DAYS}.
 * @param maxBatches optional limit on the maximum number of batches to process in a single invocation.
 *                   Must be positive and within {@value #MAX_BATCH_LIMIT}.
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Parameters for an on-demand administrative outbox purge")
public record OutboxPurgeRequest(
        // Retention period in days. Events older than (now - retentionDays) are eligible for purge.
        // Defaults to app.outbox.purge-retention-days if omitted.
        @Schema(description = "Retention period in days (defaults to system setting if omitted)", example = "14")
        @Min(0)
        @Max(MAX_RETENTION_DAYS)
        @JsonProperty("retention_days")
        Integer retentionDays,

        // Maximum number of chunks/batches to process in this single purge run.
        // Protects system throughput and controls transaction execution boundaries.
        // Defaults to app.outbox.purge-max-batches if omitted.
        @Schema(description = "Maximum number of batches to execute in this run", example = "50")
        @Min(1)
        @Max(MAX_BATCH_LIMIT)
        @JsonProperty("max_batches")
        Integer maxBatches
) {
    /**
     * Maximum allowed retention days in request (365 days / 1 year).
     * Prevents unbounded or erroneous retention inputs.
     */
    public static final int MAX_RETENTION_DAYS = 365;

    /**
     * Maximum allowed batch count in an on-demand purge request (1000 batches).
     * Guards against runaway loops or excessively long-running HTTP operations.
     */
    public static final int MAX_BATCH_LIMIT = 1000;
}
