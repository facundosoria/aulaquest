package ar.edu.utn.frc.tup.p4.shared.api.outbox;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/**
 * Summary outcome of an outbox purge execution.
 *
 * <p>Represents the comprehensive result of a completed or partially processed
 * purge operation, providing visibility into the number of records removed, the
 * number of batches evaluated, the cutoff timestamp applied, and the total
 * wall-clock duration in milliseconds.</p>
 *
 * @param deletedCount total number of deleted terminal events across all executed batches.
 * @param batchesProcessed total batches executed during this purge invocation.
 * @param cutoffTimestamp cutoff timestamp applied for deletion; records created before this timestamp were eligible.
 * @param durationMs duration of the entire operation in milliseconds.
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Outcome of an outbox purge execution")
public record OutboxPurgeResponse(
        // Total count of terminal events successfully deleted from the database.
        @Schema(description = "Total number of deleted terminal events")
        @JsonProperty("deleted_count")
        int deletedCount,

        // Total number of discrete batches/transactions executed during this purge cycle.
        @Schema(description = "Total batches executed")
        @JsonProperty("batches_processed")
        int batchesProcessed,

        // The temporal boundary applied; events created before this timestamp were purged.
        @Schema(description = "Cutoff timestamp applied for deletion")
        @JsonProperty("cutoff_timestamp")
        LocalDateTime cutoffTimestamp,

        // Total execution duration in milliseconds.
        @Schema(description = "Duration of the operation in milliseconds")
        @JsonProperty("duration_ms")
        long durationMs
) {
}
