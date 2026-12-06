package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * One report of the moderation tray: the report itself plus a light summary of
 * the reported content, so a moderator can decide without opening the thread.
 *
 * @param id report identifier
 * @param cohortId cohort identifier
 * @param targetType type of reported target
 * @param targetId identifier of reported target
 * @param targetPostId identifier of the post that contains the target
 * @param reason reason for the report
 * @param description additional description of the report
 * @param status status of the report
 * @param reporterUserId identifier of the reporter
 * @param reporterDisplayName display name of the reporter
 * @param reporterAvatarUrl avatar url of the reporter
 * @param createdAt creation instant
 * @param reviewedByUserId identifier of the reviewer
 * @param reviewedByDisplayName name of the moderator who reviewed the report, or null
 * @param reviewedAt review instant
 * @param resolutionNotes notes for the resolution
 * @param lastModifiedAt instant of the latest moderation action on the reported content, or null
 * @param targetAuthorUserId identifier of the target author
 * @param targetAuthorDisplayName display name of the target author
 * @param targetAuthorAvatarUrl avatar url of the target author
 * @param targetExcerpt excerpt of the reported content
 * @param targetHidden whether the reported content is hidden right now, or null when it no longer exists
 */
// Record component docs (one @param each) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ReportItemResponse(
        @JsonProperty("id")
        UUID id,

        @JsonProperty("cohort_id")
        UUID cohortId,

        @JsonProperty("target_type")
        String targetType,

        @JsonProperty("target_id")
        UUID targetId,

        @JsonProperty("target_post_id")
        UUID targetPostId,

        @JsonProperty("reason")
        String reason,

        @JsonProperty("description")
        String description,

        @JsonProperty("status")
        String status,

        @JsonProperty("reporter_user_id")
        UUID reporterUserId,

        @JsonProperty("reporter_display_name")
        String reporterDisplayName,

        @JsonProperty("reporter_avatar_url")
        String reporterAvatarUrl,

        @JsonProperty("created_at")
        Instant createdAt,

        @JsonProperty("reviewed_by_user_id")
        UUID reviewedByUserId,
        @JsonProperty("reviewed_by_display_name")
        String reviewedByDisplayName,

        @JsonProperty("reviewed_at")
        Instant reviewedAt,

        @JsonProperty("resolution_notes")
        String resolutionNotes,

        @JsonProperty("last_modified_at")
        Instant lastModifiedAt,

        @JsonProperty("target_author_user_id")
        UUID targetAuthorUserId,

        @JsonProperty("target_author_display_name")
        String targetAuthorDisplayName,

        @JsonProperty("target_author_avatar_url")
        String targetAuthorAvatarUrl,

        @JsonProperty("target_excerpt")
        String targetExcerpt,

        @JsonProperty("target_hidden")
        Boolean targetHidden
) {
}
