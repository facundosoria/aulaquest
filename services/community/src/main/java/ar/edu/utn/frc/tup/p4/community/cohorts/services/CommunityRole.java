package ar.edu.utn.frc.tup.p4.community.cohorts.services;

/**
 * Effective community role according to D8 permission matrix and cohort membership.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CommunityRole {

    /** Platform administrator with unconditional full permissions. */
    ADMIN,

    /** Platform or cohort manager with teacher-level permissions. */
    GESTOR,

    /** Cohort teacher with full moderation, edit, delete and validation rights. */
    PROFESSOR,

    /** Read-only teacher; can view, vote and post, but cannot moderate. */
    PROFESSOR_READ_ONLY,

    /** Designated student moderator; can edit third-party titles/tags and hide content. */
    STUDENT_MODERATOR,

    /** Regular cohort student. */
    STUDENT,

    /** Unauthenticated or non-member caller with no community privileges. */
    NONE;

    /**
     * Determines whether the role has staff or administrative authority.
     *
     * @return true for ADMIN, GESTOR and PROFESSOR
     */
    public boolean isStaffOrAdmin() {
        return this == ADMIN || this == GESTOR || this == PROFESSOR;
    }

    /**
     * Checks if this role can edit titles and tags of third-party posts.
     *
     * @return true for staff, admin and student moderators
     */
    public boolean canEditThirdPartyTitlesAndTags() {
        return isStaffOrAdmin() || this == STUDENT_MODERATOR;
    }

    /**
     * Checks if this role can edit markdown content of third-party posts/answers.
     *
     * @return true only for staff and admin
     */
    public boolean canEditThirdPartyContent() {
        return isStaffOrAdmin();
    }

    /**
     * Checks if this role can delete third-party posts and answers.
     *
     * @return true only for staff and admin
     */
    public boolean canDeleteThirdPartyContent() {
        return isStaffOrAdmin();
    }

    /**
     * Checks if the user is an active member or administrator with community access.
     *
     * @return true for all roles except NONE
     */
    public boolean hasAccess() {
        return this != NONE;
    }
}
