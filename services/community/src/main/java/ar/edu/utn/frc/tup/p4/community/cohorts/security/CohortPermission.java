package ar.edu.utn.frc.tup.p4.community.cohorts.security;

/**
 * Single action a cohort member may perform, mapped one-to-one to a
 * {@link CohortPermissions} boolean of the D8 matrix (informe §10).
 */
@SuppressWarnings("PMD.CommentSize")
public enum CohortPermission {

    /** Create posts, answers and comments in the cohort community. */
    CREATE_POSTS,

    /** Reply to posts and answer questions. */
    REPLY,

    /** Vote posts and answers up or down. */
    VOTE,

    /** Edit titles and tags of content authored by someone else. */
    EDIT_TAGS_AND_TITLES,

    /** Close and reopen questions. */
    CLOSE_QUESTIONS,

    /** Mark questions as duplicates of a canonical one. */
    MARK_DUPLICATES,

    /** Hide and restore moderated content. */
    HIDE_CONTENT,

    /** List and resolve content reports. */
    MANAGE_REPORTS,

    /** Stamp or unstamp content with the official teacher seal. */
    VALIDATE_OFFICIALLY,

    /** Lock posts against further interaction. */
    LOCK_POSTS,

    /** Feature posts in the cohort feed. */
    FEATURE_POSTS,

    /** Assign or revoke student moderators. */
    ASSIGN_MODERATORS,

    /** Read the moderation audit log. */
    VIEW_AUDIT,

    /** Create and edit forums of the cohort. */
    CREATE_FORUMS
}
