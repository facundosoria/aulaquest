package ar.edu.utn.frc.tup.p4.community.moderation.domain;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;

/**
 * Value object encapsulating moderation audit log details.
 *
 * @param cohortId unique identifier of the cohort
 * @param user moderator user identity
 * @param role effective community role
 * @param action moderation action (e.g. EDIT_TITLE, EDIT_TAGS, EDIT_BODY)
 * @param targetType target entity type (e.g. 'POST', 'ANSWER')
 * @param targetId target entity unique identifier
 * @param reason justification provided by the moderator
 * @param before previous state or value
 * @param after updated state or value
 */
@SuppressWarnings("PMD.CommentSize")
public record ModerationAuditEntry(
        UUID cohortId,
        UserIdentity user,
        CommunityRole role,
        String action,
        String targetType,
        UUID targetId,
        String reason,
        Object before,
        Object after
) {
}
