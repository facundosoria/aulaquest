package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import java.util.UUID;

/**
 * Content and author addressed by an event.
 * @param cohortId cohort the content belongs to
 * @param targetType kind of content being referenced
 * @param targetId identifier of the referenced content
 * @param authorUserId author of the content, the notification recipient
 * @param postTitle parent thread title shown in the notice
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record CommunityEventTarget(
        UUID cohortId,
        CommunityEventTargetType targetType,
        UUID targetId,
        UUID authorUserId,
        String postTitle) {
}
