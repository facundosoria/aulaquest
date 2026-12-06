package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteResponse;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Detailed representation of a post thread, including answers and tags.
 *
 * @param id identifier of the post
 * @param cohortId identifier of the cohort
 * @param forumId identifier of the forum
 * @param authorUserId identifier of the author
 * @param author author id and display name (HU-C5.1)
 * @param postType type of post
 * @param challengeId challenge identifier if resolution
 * @param title title of the post
 * @param contentMarkdown body in {@code contentFormat}, or null if deleted
 * @param status post status
 * @param canonicalPostId reference if DUPLICATE
 * @param canonicalPost id and title of the original question, or null if not a duplicate
 * @param score net voting score
 * @param upvotesCount total upvotes
 * @param downvotesCount total downvotes
 * @param myVote current user active vote: 1, -1, or 0
 * @param answersCount total number of answers
 * @param viewsCount total views count
 * @param isFeatured whether post is featured
 * @param isTeacherValidated whether validated by teacher
 * @param isDeleted whether post is soft-deleted
 * @param createdAt creation timestamp
 * @param updatedAt last update timestamp
 * @param tags tags associated with the post
 * @param attachments attachments linked to the post
 * @param comments direct comments on the post
 * @param answers ordered list of answers for current page, each with its author
 * @param page current answers page number
 * @param size answers page size
 * @param totalAnswers total answers count
 * @param totalPages total answer pages
 * @param agentNotes agent notes of the thread, oldest first and not paginated (D19)
 * @param editableUntil last instant the author may edit the post, or null when there is no limit
 * @param forumArchived whether the forum of the thread is archived, which makes the thread read-only for participation
 * @param contentFormat MARKDOWN or HTML; null when the body is withheld like contentMarkdown
 */
@SuppressWarnings("PMD.CommentSize")
public record PostDetailResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("forum_id") UUID forumId,
        @JsonProperty("author_user_id") UUID authorUserId,
        @JsonProperty("author") PostAuthorResponse author,
        @JsonProperty("post_type") String postType,
        @JsonProperty("challenge_id") UUID challengeId,
        @JsonProperty("title") String title,
        @JsonProperty("content_markdown") String contentMarkdown,
        @JsonProperty("status") String status,
        @JsonProperty("canonical_post_id") UUID canonicalPostId,
        @JsonProperty("canonical_post") CanonicalPostResponse canonicalPost,
        @JsonProperty("score") int score,
        @JsonProperty("upvotes_count") int upvotesCount,
        @JsonProperty("downvotes_count") int downvotesCount,
        @JsonProperty("my_vote") int myVote,
        @JsonProperty("answers_count") int answersCount,
        @JsonProperty("views_count") int viewsCount,
        @JsonProperty("is_featured") boolean isFeatured,
        @JsonProperty("is_teacher_validated") boolean isTeacherValidated,
        @JsonProperty("is_deleted") boolean isDeleted,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("tags") List<TagResponse> tags,
        @JsonProperty("attachments") List<PostAttachmentResponse> attachments,
        @JsonProperty("comments") List<PostCommentResponse> comments,
        @JsonProperty("answers") List<ThreadAnswerResponse> answers,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total_answers") long totalAnswers,
        @JsonProperty("total_pages") int totalPages,
        @JsonProperty("agent_notes") List<AgentNoteResponse> agentNotes,
        @JsonProperty("editable_until") Instant editableUntil,
        @JsonProperty("forum_archived") boolean forumArchived,
        @JsonProperty("content_format") String contentFormat
) {

    /**
     * Backward-compatible constructor for a thread without a content format; it reads as MARKDOWN.
     *
     * @param pId identifier of the post
     * @param pCohortId identifier of the cohort
     * @param pForumId identifier of the forum
     * @param pAuthorUserId identifier of the author
     * @param pAuthor author id and display name
     * @param pPostType type of post
     * @param pChallengeId challenge identifier if resolution
     * @param pTitle title of the post
     * @param pContentMarkdown markdown body, or null if deleted
     * @param pStatus post status
     * @param pCanonicalPostId reference if DUPLICATE
     * @param pCanonicalPost id and title of the original question
     * @param pScore net voting score
     * @param pUpvotesCount total upvotes
     * @param pDownvotesCount total downvotes
     * @param pMyVote current user active vote
     * @param pAnswersCount total number of answers
     * @param pViewsCount total views count
     * @param pIsFeatured whether post is featured
     * @param pIsTeacherValidated whether validated by teacher
     * @param pIsDeleted whether post is soft-deleted
     * @param pCreatedAt creation timestamp
     * @param pUpdatedAt last update timestamp
     * @param pTags tags associated with the post
     * @param pAttachments attachments linked to the post
     * @param pComments direct comments on the post
     * @param pAnswers answers of the current page
     * @param pPage current answers page number
     * @param pSize answers page size
     * @param pTotalAnswers total answers count
     * @param pTotalPages total answer pages
     * @param pAgentNotes agent notes of the thread
     * @param pEditableUntil last instant the author may edit the post
     * @param pForumArchived whether the forum of the thread is archived
     */
    public PostDetailResponse(UUID pId, UUID pCohortId, UUID pForumId, UUID pAuthorUserId, PostAuthorResponse pAuthor,
                              String pPostType, UUID pChallengeId, String pTitle, String pContentMarkdown,
                              String pStatus, UUID pCanonicalPostId, CanonicalPostResponse pCanonicalPost,
                              int pScore, int pUpvotesCount, int pDownvotesCount, int pMyVote, int pAnswersCount,
                              int pViewsCount, boolean pIsFeatured, boolean pIsTeacherValidated, boolean pIsDeleted,
                              Instant pCreatedAt, Instant pUpdatedAt, List<TagResponse> pTags,
                              List<PostAttachmentResponse> pAttachments, List<PostCommentResponse> pComments,
                              List<ThreadAnswerResponse> pAnswers, int pPage, int pSize, long pTotalAnswers,
                              int pTotalPages, List<AgentNoteResponse> pAgentNotes, Instant pEditableUntil,
                              boolean pForumArchived) {
        this(pId, pCohortId, pForumId, pAuthorUserId, pAuthor, pPostType, pChallengeId, pTitle, pContentMarkdown, pStatus,
                pCanonicalPostId, pCanonicalPost, pScore, pUpvotesCount, pDownvotesCount, pMyVote, pAnswersCount,
                pViewsCount, pIsFeatured, pIsTeacherValidated, pIsDeleted, pCreatedAt, pUpdatedAt, pTags, pAttachments,
                pComments, pAnswers, pPage, pSize, pTotalAnswers, pTotalPages, pAgentNotes, pEditableUntil,
                pForumArchived, ContentFormat.MARKDOWN.name());
    }

    /**
     * Copies the thread with every author name (post, answers and all their
     * comments) taken from one resolved batch.
     * @param authors resolved authors by user id
     * @return the same thread with {@code author.display_name} everywhere
     */
    public PostDetailResponse withAuthorNames(final Map<UUID, PostAuthorResponse> authors) {
        return new PostDetailResponse(id, cohortId, forumId, authorUserId,
                new PostAuthorResponse(authorUserId).named(authors), postType, challengeId, title,
                contentMarkdown, status, canonicalPostId, canonicalPost, score, upvotesCount, downvotesCount, myVote,
                answersCount, viewsCount, isFeatured, isTeacherValidated, isDeleted, createdAt, updatedAt, tags, attachments,
                comments.stream().map(comment -> comment.withAuthorNames(authors)).toList(),
                answers.stream().map(answer -> answer.withAuthorNames(authors)).toList(),
                page, size, totalAnswers, totalPages, agentNotes, editableUntil,
                forumArchived, contentFormat);
    }
}
