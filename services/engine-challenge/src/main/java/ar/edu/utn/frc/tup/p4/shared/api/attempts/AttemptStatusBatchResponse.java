package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Status for each requested identifier, in request order.
 * @param attempts found and missing attempts
 */
public record AttemptStatusBatchResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        List<Entry> attempts) {

    /** A found or missing attempt. */
    @Schema(name = "AttemptStatusBatchEntry", anyOf = {Found.class, Missing.class})
    public interface Entry {
    }

    /** Status and publication information for an existing attempt.
     * @param attemptId attempt identifier
     * @param found always true
     * @param status lifecycle status
     * @param closed whether the attempt is terminal
     * @param closureReason exceptional closure reason, when present
     * @param completedAt closure time, when present
     * @param closureEventPublished recorded broker acknowledgement, or null when unknown
     */
    @SuppressWarnings("PMD.CommentSize")
    @Schema(name = "AttemptStatusBatchFound")
    public record Found(
            @JsonProperty("attempt_id")
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            UUID attemptId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            boolean found,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            AttemptStatus status,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            boolean closed,
            @JsonProperty("closure_reason")
            @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
            String closureReason,
            @JsonProperty("completed_at")
            @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
            Instant completedAt,
            @JsonProperty("closure_event_published")
            @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
            Boolean closureEventPublished) implements Entry {
    }

    /** An identifier with no available attempt.
     * @param attemptId requested identifier
     * @param found always false
     */
    @Schema(name = "AttemptStatusBatchMissing")
    public record Missing(
            @JsonProperty("attempt_id")
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            UUID attemptId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            boolean found) implements Entry {
    }
}
