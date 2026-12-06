package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Receipt that contradicted a stored grade revision and was not applied.
 *
 * @param attemptId attempt the receipt refers to
 * @param source academic authority
 * @param sourceRevision revision the receipt claims
 * @param sourceEventId event that carried it
 * @param sourceAuditId audit identity it carries
 * @param quality grade it carries
 * @param reason event-id-reused, revision-reused or audit-id-reused
 * @param detectedAt time Motor detected it
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Contradictory grade revision receipt kept for manual resolution")
public record GradeRevisionConflictResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        String source,
        @JsonProperty("source_revision")
        Integer sourceRevision,
        @JsonProperty("source_event_id")
        UUID sourceEventId,
        @JsonProperty("source_audit_id")
        String sourceAuditId,
        BigDecimal quality,
        String reason,
        @JsonProperty("detected_at")
        Instant detectedAt) {
}
