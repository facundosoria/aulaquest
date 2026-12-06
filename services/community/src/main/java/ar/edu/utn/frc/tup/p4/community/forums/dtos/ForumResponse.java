package ar.edu.utn.frc.tup.p4.community.forums.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * One official forum of a cohort community.
 *
 * @param id forum identifier
 * @param cohortId owning cohort
 * @param title display title
 * @param description optional description, null when absent
 * @param displayOrder ascending position in the forum selector
 * @param isOfficial always true for forums created by teachers
 * @param isArchived archived forums stay listed and readable, but are read-only for participation
 * @param createdByUserId teacher or admin who created it
 * @param createdAt creation timestamp
 */
// Record component docs (one @param each) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ForumResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("title") String title,
        @JsonProperty("description") String description,
        @JsonProperty("display_order") int displayOrder,
        @JsonProperty("is_official") boolean isOfficial,
        @JsonProperty("is_archived") boolean isArchived,
        @JsonProperty("created_by_user_id") UUID createdByUserId,
        @JsonProperty("created_at") Instant createdAt
) {
}
