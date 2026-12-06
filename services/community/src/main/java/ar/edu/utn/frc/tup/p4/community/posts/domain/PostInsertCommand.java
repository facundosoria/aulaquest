package ar.edu.utn.frc.tup.p4.community.posts.domain;

import java.util.UUID;

/**
 * Command carrying parameters required to persist a post.
 *
 * @param postId new post identifier
 * @param forumId target forum identifier
 * @param cohortId owning cohort identifier
 * @param authorId author user identifier
 * @param postType post type (QUESTION or CHALLENGE_RESOLUTION)
 * @param challengeId optional challenge identifier
 * @param title validated title
 * @param contentMarkdown validated source, written in {@code contentFormat}
 * @param authorRoleName name of the role the author held in the cohort when publishing; null when unknown
 * @param contentFormat MARKDOWN or HTML
 */
@SuppressWarnings("PMD.CommentSize")
public record PostInsertCommand(
        UUID postId,
        UUID forumId,
        UUID cohortId,
        UUID authorId,
        String postType,
        UUID challengeId,
        String title,
        String contentMarkdown,
        String authorRoleName,
        String contentFormat
) {

    /**
     * Convenience constructor for a Markdown post.
     *
     * @param pPostId new post identifier
     * @param pForumId target forum identifier
     * @param pCohortId owning cohort identifier
     * @param pAuthorId author user identifier
     * @param pPostType post type
     * @param pChallengeId optional challenge identifier
     * @param pTitle validated title
     * @param pContentMarkdown validated Markdown source
     * @param pAuthorRoleName role of the author, or null
     */
    public PostInsertCommand(final UUID pPostId, final UUID pForumId, final UUID pCohortId, final UUID pAuthorId,
                             final String pPostType, final UUID pChallengeId, final String pTitle,
                             final String pContentMarkdown, final String pAuthorRoleName) {
        this(pPostId, pForumId, pCohortId, pAuthorId, pPostType, pChallengeId, pTitle, pContentMarkdown, pAuthorRoleName,
                ContentFormat.MARKDOWN.name());
    }
}
