package ar.edu.utn.frc.tup.p4.community.agentnotes.domain;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import java.util.UUID;

/**
 * A forum message that may call the agent, with the thread state the
 * trigger rules need and the context sent to llm-service.
 *
 * @param cohortId cohort of the thread
 * @param postId thread the note belongs to
 * @param postType QUESTION or CHALLENGE_RESOLUTION
 * @param postStatus current status of the thread
 * @param threadTitle title of the question
 * @param trigger kind of mentioning message
 * @param triggerId identifier of the mentioning message
 * @param answerId answer that mentioned or holds the comment, or null
 * @param commentId comment that mentioned, or null
 * @param text full text of the mentioning message
 * @param parentText question or answer the message replies to, or null
 * @param textFormat format of {@code text}: MARKDOWN, HTML or TEXT
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record AgentMention(
        UUID cohortId,
        UUID postId,
        String postType,
        String postStatus,
        String threadTitle,
        AgentNoteTrigger trigger,
        UUID triggerId,
        UUID answerId,
        UUID commentId,
        String text,
        String parentText,
        String textFormat) {

    /**
     * Mention whose text is Markdown, the format of every message before formats existed.
     *
     * @param pCohortId cohort of the thread
     * @param pPostId thread the note belongs to
     * @param pPostType QUESTION or CHALLENGE_RESOLUTION
     * @param pPostStatus current status of the thread
     * @param pThreadTitle title of the question
     * @param pTrigger kind of mentioning message
     * @param pTriggerId identifier of the mentioning message
     * @param pAnswerId answer that mentioned or holds the comment, or null
     * @param pCommentId comment that mentioned, or null
     * @param pText full text of the mentioning message
     * @param pParentText question or answer the message replies to, or null
     */
    public AgentMention(final UUID pCohortId, final UUID pPostId, final String pPostType, final String pPostStatus,
                        final String pThreadTitle, final AgentNoteTrigger pTrigger, final UUID pTriggerId,
                        final UUID pAnswerId, final UUID pCommentId, final String pText, final String pParentText) {
        this(pCohortId, pPostId, pPostType, pPostStatus, pThreadTitle, pTrigger, pTriggerId, pAnswerId, pCommentId, pText,
                pParentText, ContentFormat.MARKDOWN.name());
    }
}
