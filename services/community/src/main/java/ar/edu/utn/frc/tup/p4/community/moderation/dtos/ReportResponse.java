package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Representation of a content report.
 *
 * @param id unique identifier of the report
 * @param cohortId identifier of the cohort the content belongs to
 * @param targetType kind of reported content
 * @param targetId identifier of the reported content
 * @param reason report reason
 * @param description free text detail, or null
 * @param status report status
 * @param createdAt creation timestamp
 */
// Record component docs (one @param each) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ReportResponse(
        @JsonProperty("id")
        UUID id,

        @JsonProperty("cohort_id")
        UUID cohortId,

        @JsonProperty("target_type")
        String targetType,

        @JsonProperty("target_id")
        UUID targetId,

        @JsonProperty("reason")
        String reason,

        @JsonProperty("description")
        String description,

        @JsonProperty("status")
        String status,

        @JsonProperty("created_at")
        Instant createdAt
) {
}
