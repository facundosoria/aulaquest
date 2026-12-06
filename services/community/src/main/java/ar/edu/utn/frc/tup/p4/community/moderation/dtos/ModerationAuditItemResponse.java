package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonRawValue;
import java.time.Instant;
import java.util.UUID;

/**
 * One entry of the moderation history of a cohort.
 * @param id audit entry identifier
 * @param moderatorUserId user who performed the action
 * @param moderatorDisplayName full name of that user, or a placeholder when users-service cannot tell
 * @param moderatorSystemRole platform role of that user at that moment
 * @param isCohortModeratorDelegation whether it acted as a student moderator
 * @param action action code, for example {@code HIDE_CONTENT}
 * @param targetType POST, ANSWER, COMMENT, AGENT_NOTE or COMMUNITY
 * @param targetId identifier of the moderated content
 * @param targetPostId question that contains the target (the target itself for a POST), or null when the target
 *                     no longer exists or is not content
 * @param targetExcerpt current short plain-text excerpt of the target, read when the audit is queried (not
 *                     the text at moderation time), or null when it cannot be resolved
 * @param reason reason given by the moderator
 * @param details before and after states, as a JSON object
 * @param createdAt instant the action was recorded
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ModerationAuditItemResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("moderator_user_id") UUID moderatorUserId,
        @JsonProperty("moderator_display_name") String moderatorDisplayName,
        @JsonProperty("moderator_system_role") String moderatorSystemRole,
        @JsonProperty("is_cohort_moderator_delegation") boolean isCohortModeratorDelegation,
        @JsonProperty("action") String action,
        @JsonProperty("target_type") String targetType,
        @JsonProperty("target_id") UUID targetId,
        @JsonProperty("target_post_id") UUID targetPostId,
        @JsonProperty("target_excerpt") String targetExcerpt,
        @JsonProperty("reason") String reason,
        @JsonRawValue @JsonProperty("details") String details,
        @JsonProperty("created_at") Instant createdAt
) {

    /**
     * Maps a stored audit entry.
     * @param entity persisted entry
     * @param moderatorDisplayName name of the moderator, already resolved by the caller
     * @param targetPostId question that contains the target, already resolved by the caller; may be null
     * @param targetExcerpt excerpt of the target, already resolved by the caller; may be null
     * @return the response item; {@code details} stays the stored JSON text
     */
    public static ModerationAuditItemResponse from(final ModerationAuditLogEntity entity,
                                                   final String moderatorDisplayName,
                                                   final UUID targetPostId,
                                                   final String targetExcerpt) {
        return new ModerationAuditItemResponse(entity.getId(), entity.getModeratorUserId(),
                moderatorDisplayName, entity.getModeratorSystemRole(), entity.isCohortModeratorDelegation(), entity.getAction(),
                entity.getTargetType(), entity.getTargetId(), targetPostId, targetExcerpt, entity.getReason(),
                entity.getDetails(), entity.getCreatedAt());
    }
}
