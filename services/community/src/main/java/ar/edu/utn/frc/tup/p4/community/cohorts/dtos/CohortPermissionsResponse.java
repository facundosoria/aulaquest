package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermissions;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * D8 permission matrix as exposed by {@code /me}: the 14 {@code can_*} flags
 * of {@link CohortPermissions} in snake_case.
 *
 * @param canCreatePosts create posts, answers and comments
 * @param canReply reply to posts and answer questions
 * @param canVote vote posts and answers
 * @param canEditTagsAndTitles edit titles and tags of third-party content
 * @param canCloseQuestions close and reopen questions
 * @param canMarkDuplicates mark questions as duplicates
 * @param canHideContent hide and restore moderated content
 * @param canManageReports list and resolve content reports
 * @param canValidateOfficially stamp content with the official teacher seal
 * @param canLockPosts lock posts against further interaction
 * @param canFeaturePosts feature posts in the cohort feed
 * @param canAssignModerators assign or revoke student moderators
 * @param canViewAudit read the moderation audit log
 * @param canCreateForums create and edit forums of the cohort
 */
// Record component docs (one @param each) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record CohortPermissionsResponse(
        @JsonProperty("can_create_posts") boolean canCreatePosts,
        @JsonProperty("can_reply") boolean canReply,
        @JsonProperty("can_vote") boolean canVote,
        @JsonProperty("can_edit_tags_and_titles") boolean canEditTagsAndTitles,
        @JsonProperty("can_close_questions") boolean canCloseQuestions,
        @JsonProperty("can_mark_duplicates") boolean canMarkDuplicates,
        @JsonProperty("can_hide_content") boolean canHideContent,
        @JsonProperty("can_manage_reports") boolean canManageReports,
        @JsonProperty("can_validate_officially") boolean canValidateOfficially,
        @JsonProperty("can_lock_posts") boolean canLockPosts,
        @JsonProperty("can_feature_posts") boolean canFeaturePosts,
        @JsonProperty("can_assign_moderators") boolean canAssignModerators,
        @JsonProperty("can_view_audit") boolean canViewAudit,
        @JsonProperty("can_create_forums") boolean canCreateForums
) {

    /**
     * Maps the domain permission set to its wire representation.
     *
     * @param permissions domain permissions of the effective role
     * @return the same matrix with snake_case names
     */
    public static CohortPermissionsResponse from(final CohortPermissions permissions) {
        return new CohortPermissionsResponse(
                permissions.canCreatePosts(), permissions.canReply(), permissions.canVote(),
                permissions.canEditTagsAndTitles(), permissions.canCloseQuestions(),
                permissions.canMarkDuplicates(), permissions.canHideContent(),
                permissions.canManageReports(), permissions.canValidateOfficially(),
                permissions.canLockPosts(), permissions.canFeaturePosts(),
                permissions.canAssignModerators(), permissions.canViewAudit(),
                permissions.canCreateForums());
    }
}
