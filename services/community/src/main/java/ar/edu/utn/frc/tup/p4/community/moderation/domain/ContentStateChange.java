package ar.edu.utn.frc.tup.p4.community.moderation.domain;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import java.util.UUID;

/**
 * What a moderation action changed on a target: enough for the caller to write
 * the audit entry, resolve the linked report and notify the author without
 * touching the content entities again.
 *
 * @param targetType kind of moderated content
 * @param targetId identifier of the moderated content
 * @param cohortId cohort the content belongs to
 * @param authorUserId author of the content, the notification recipient
 * @param role effective role the acting moderator resolved to
 * @param hidden whether the content is hidden after the action
 * @param before state captured before the action, for the audit details
 * @param after state captured after the action, for the audit details
 * @param postTitle title of the post that holds the content, for the author notice
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ContentStateChange(
        ReportTargetType targetType,
        UUID targetId,
        UUID cohortId,
        UUID authorUserId,
        CommunityRole role,
        boolean hidden,
        Object before,
        Object after,
        String postTitle) {
}
