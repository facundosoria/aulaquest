package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Representation of an answer in a post thread.
 *
 * @param id unique identifier of the answer
 * @param postId identifier of parent post
 * @param authorUserId identifier of author user
 * @param contentMarkdown content in {@code contentFormat}, or null if deleted or hidden from non-staff
 * @param score net voting score
 * @param upvotesCount count of upvotes
 * @param downvotesCount count of downvotes
 * @param myVote current user active vote: 1, -1, or 0
 * @param isAccepted whether accepted by author
 * @param isTeacherValidated whether validated by teacher
 * @param isHidden whether answer was hidden by moderation
 * @param isDeleted whether answer was soft-deleted
 * @param createdAt creation timestamp
 * @param updatedAt last update timestamp
 * @param comments child comments for this answer
 * @param attachments attachments of this answer
 * @param editableUntil last instant the author may edit it, or null when there is no limit
 * @param contentFormat MARKDOWN or HTML; null when the content is withheld like contentMarkdown
 */
@SuppressWarnings("PMD.CommentSize")
public record PostAnswerResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("post_id") UUID postId,
        @JsonProperty("author_user_id") UUID authorUserId,
        @JsonProperty("content_markdown") String contentMarkdown,
        @JsonProperty("score") int score,
        @JsonProperty("upvotes_count") int upvotesCount,
        @JsonProperty("downvotes_count") int downvotesCount,
        @JsonProperty("my_vote") int myVote,
        @JsonProperty("is_accepted") boolean isAccepted,
        @JsonProperty("is_teacher_validated") boolean isTeacherValidated,
        @JsonProperty("is_hidden") boolean isHidden,
        @JsonProperty("is_deleted") boolean isDeleted,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("comments") List<PostCommentResponse> comments,
        @JsonProperty("attachments") List<PostAttachmentResponse> attachments,
        @JsonProperty("editable_until") Instant editableUntil,
        @JsonProperty("content_format") String contentFormat
) {

    /**
     * Backward-compatible constructor for answers without a content format; it reads as MARKDOWN.
     *
     * @param pId answer id
     * @param pPostId post id
     * @param pAuthorUserId author id
     * @param pContentMarkdown markdown content
     * @param pScore score
     * @param pUpvotesCount upvotes
     * @param pDownvotesCount downvotes
     * @param pMyVote my vote
     * @param pIsAccepted accepted
     * @param pIsTeacherValidated validated
     * @param pIsHidden hidden
     * @param pIsDeleted deleted
     * @param pCreatedAt created at
     * @param pUpdatedAt updated at
     * @param pComments comments
     * @param pAttachments attachments
     * @param pEditableUntil editable until
     */
    public PostAnswerResponse(UUID pId, UUID pPostId, UUID pAuthorUserId, String pContentMarkdown,
                              int pScore, int pUpvotesCount, int pDownvotesCount, int pMyVote,
                              boolean pIsAccepted, boolean pIsTeacherValidated, boolean pIsHidden,
                              boolean pIsDeleted, Instant pCreatedAt, Instant pUpdatedAt,
                              List<PostCommentResponse> pComments, List<PostAttachmentResponse> pAttachments,
                              Instant pEditableUntil) {
        this(pId, pPostId, pAuthorUserId, pContentMarkdown, pScore, pUpvotesCount, pDownvotesCount,
                pMyVote, pIsAccepted, pIsTeacherValidated, pIsHidden, pIsDeleted, pCreatedAt, pUpdatedAt,
                pComments, pAttachments, pEditableUntil, ContentFormat.MARKDOWN.name());
    }

    /**
     * Backward-compatible constructor for answers without attachments.
     *
     * @param pId answer id
     * @param pPostId post id
     * @param pAuthorUserId author id
     * @param pContentMarkdown markdown content
     * @param pScore score
     * @param pUpvotesCount upvotes
     * @param pDownvotesCount downvotes
     * @param pMyVote my vote
     * @param pIsAccepted accepted
     * @param pIsTeacherValidated validated
     * @param pIsHidden hidden
     * @param pIsDeleted deleted
     * @param pCreatedAt created at
     * @param pUpdatedAt updated at
     * @param pComments comments
     * @param pEditableUntil editable until
     */
    public PostAnswerResponse(UUID pId, UUID pPostId, UUID pAuthorUserId, String pContentMarkdown,
                              int pScore, int pUpvotesCount, int pDownvotesCount, int pMyVote,
                              boolean pIsAccepted, boolean pIsTeacherValidated, boolean pIsHidden,
                              boolean pIsDeleted, Instant pCreatedAt, Instant pUpdatedAt,
                              List<PostCommentResponse> pComments, Instant pEditableUntil) {
        this(pId, pPostId, pAuthorUserId, pContentMarkdown, pScore, pUpvotesCount, pDownvotesCount,
                pMyVote, pIsAccepted, pIsTeacherValidated, pIsHidden, pIsDeleted, pCreatedAt, pUpdatedAt,
                pComments, List.of(), pEditableUntil, ContentFormat.MARKDOWN.name());
    }

    /**
     * Copies the answer with the last instant its author may edit it.
     * @param deadline end of the edit window, or null when there is no limit
     * @return the same answer with {@code editable_until}
     */
    public PostAnswerResponse withEditableUntil(final Instant deadline) {
        return new PostAnswerResponse(id, postId, authorUserId, contentMarkdown, score, upvotesCount,
                downvotesCount, myVote, isAccepted, isTeacherValidated, isHidden, isDeleted, createdAt, updatedAt,
                comments, attachments, deadline, contentFormat);
    }

    /**
     * Copies the answer with other comments, such as the same ones named.
     * @param namedComments comments of this answer
     * @return the same answer with those comments
     */
    public PostAnswerResponse withComments(final List<PostCommentResponse> namedComments) {
        return new PostAnswerResponse(id, postId, authorUserId, contentMarkdown, score, upvotesCount,
                downvotesCount, myVote, isAccepted, isTeacherValidated, isHidden, isDeleted, createdAt, updatedAt,
                List.copyOf(namedComments), attachments, editableUntil, contentFormat);
    }

    /**
     * Copies the answer with attachments.
     * @param newAttachments attachments of this answer
     * @return the same answer with those attachments
     */
    public PostAnswerResponse withAttachments(final List<PostAttachmentResponse> newAttachments) {
        return new PostAnswerResponse(id, postId, authorUserId, contentMarkdown, score, upvotesCount,
                downvotesCount, myVote, isAccepted, isTeacherValidated, isHidden, isDeleted, createdAt, updatedAt,
                comments, newAttachments == null ? List.of() : List.copyOf(newAttachments), editableUntil,
                contentFormat);
    }
}
