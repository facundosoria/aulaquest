package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;

/**
 * Effective permission set of a user within a cohort: the D8 matrix of the
 * informe §10 as the single source of truth. Wire names are snake_case
 * (Jackson global configuration), matching the {@code /me} contract.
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
public record CohortPermissions(
        boolean canCreatePosts,
        boolean canReply,
        boolean canVote,
        boolean canEditTagsAndTitles,
        boolean canCloseQuestions,
        boolean canMarkDuplicates,
        boolean canHideContent,
        boolean canManageReports,
        boolean canValidateOfficially,
        boolean canLockPosts,
        boolean canFeaturePosts,
        boolean canAssignModerators,
        boolean canViewAudit,
        boolean canCreateForums) {

    /**
     * Builds the permission set of the given effective role following the
     * D8 matrix: every member reads, publishes, replies and votes; students
     * moderators add title/tag edits and light moderation; only staff and
     * admin moderate fully; only {@link CommunityRole#PROFESSOR_READ_ONLY}
     * among the read-only roles can view the audit log.
     *
     * @param role effective community role
     * @return the permissions of the role; all {@code false} for {@code null}
     * or {@link CommunityRole#NONE}
     */
    public static CohortPermissions forRole(final CommunityRole role) {
        if (role == null || role == CommunityRole.NONE) {
            return new CohortPermissions(false, false, false, false, false, false,
                    false, false, false, false, false, false, false, false);
        }

        final boolean member = true;
        final boolean staffOrAdmin = role.isStaffOrAdmin();
        final boolean studentModerator = role == CommunityRole.STUDENT_MODERATOR;
        final boolean readOnlyTeacher = role == CommunityRole.PROFESSOR_READ_ONLY;
        final boolean moderate = staffOrAdmin || studentModerator;

        return new CohortPermissions(
                member, member, member,
                moderate,
                moderate,
                moderate,
                moderate,
                moderate,
                staffOrAdmin,
                staffOrAdmin,
                staffOrAdmin,
                staffOrAdmin,
                staffOrAdmin || readOnlyTeacher,
                staffOrAdmin);
    }

    /**
     * Tells whether this permission set grants the given permission.
     *
     * @param permission action to check
     * @return true if the permission is granted
     */
    public boolean allows(final CohortPermission permission) {
        return switch (permission) {
            case CREATE_POSTS -> canCreatePosts;
            case REPLY -> canReply;
            case VOTE -> canVote;
            case EDIT_TAGS_AND_TITLES -> canEditTagsAndTitles;
            case CLOSE_QUESTIONS -> canCloseQuestions;
            case MARK_DUPLICATES -> canMarkDuplicates;
            case HIDE_CONTENT -> canHideContent;
            case MANAGE_REPORTS -> canManageReports;
            case VALIDATE_OFFICIALLY -> canValidateOfficially;
            case LOCK_POSTS -> canLockPosts;
            case FEATURE_POSTS -> canFeaturePosts;
            case ASSIGN_MODERATORS -> canAssignModerators;
            case VIEW_AUDIT -> canViewAudit;
            case CREATE_FORUMS -> canCreateForums;
        };
    }
}
