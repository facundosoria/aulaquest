package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Representation of a comment on a post or answer.
 *
 * @param id unique identifier of the comment
 * @param cohortId cohort identifier
 * @param postId parent post identifier
 * @param answerId parent answer identifier, or null
 * @param authorUserId identifier of author user
 * @param author author id and display name (HU-C5.1)
 * @param contentText comment text in {@code contentFormat}, or null if deleted
 * @param isHidden whether comment is hidden
 * @param isDeleted whether comment was soft-deleted
 * @param createdAt creation timestamp
 * @param attachments attachments of this comment
 * @param editableUntil last instant the author may edit it, or null when there is no limit
 * @param contentFormat MARKDOWN or TEXT; null when the content is withheld like contentText
 */
@SuppressWarnings("PMD.CommentSize")
public record PostCommentResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("post_id") UUID postId,
        @JsonProperty("answer_id") UUID answerId,
        @JsonProperty("author_user_id") UUID authorUserId,
        @JsonProperty("author") PostAuthorResponse author,
        @JsonProperty("content_text") String contentText,
        @JsonProperty("is_hidden") boolean isHidden,
        @JsonProperty("is_deleted") boolean isDeleted,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("attachments") List<PostAttachmentResponse> attachments,
        @JsonProperty("editable_until") Instant editableUntil,
        @JsonProperty("content_format") String contentFormat
) {

    /**
     * Backward-compatible constructor for comments without a content format; it reads as TEXT.
     *
     * @param pId comment id
     * @param pCohortId cohort id
     * @param pPostId post id
     * @param pAnswerId answer id
     * @param pAuthorUserId author id
     * @param pAuthor author dto
     * @param pContentText content text
     * @param pIsHidden is hidden
     * @param pIsDeleted is deleted
     * @param pCreatedAt created at
     * @param pAttachments attachments
     * @param pEditableUntil editable until
     */
    public PostCommentResponse(UUID pId, UUID pCohortId, UUID pPostId, UUID pAnswerId, UUID pAuthorUserId,
                               PostAuthorResponse pAuthor, String pContentText, boolean pIsHidden,
                               boolean pIsDeleted, Instant pCreatedAt, List<PostAttachmentResponse> pAttachments,
                               Instant pEditableUntil) {
        this(pId, pCohortId, pPostId, pAnswerId, pAuthorUserId, pAuthor, pContentText, pIsHidden, pIsDeleted,
                pCreatedAt, pAttachments, pEditableUntil, ContentFormat.TEXT.name());
    }

    /**
     * Backward-compatible constructor for comments without attachments.
     *
     * @param pId comment id
     * @param pCohortId cohort id
     * @param pPostId post id
     * @param pAnswerId answer id
     * @param pAuthorUserId author id
     * @param pAuthor author dto
     * @param pContentText content text
     * @param pIsHidden is hidden
     * @param pIsDeleted is deleted
     * @param pCreatedAt created at
     * @param pEditableUntil editable until
     */
    public PostCommentResponse(UUID pId, UUID pCohortId, UUID pPostId, UUID pAnswerId, UUID pAuthorUserId,
                               PostAuthorResponse pAuthor, String pContentText, boolean pIsHidden,
                               boolean pIsDeleted, Instant pCreatedAt, Instant pEditableUntil) {
        this(pId, pCohortId, pPostId, pAnswerId, pAuthorUserId, pAuthor, pContentText, pIsHidden, pIsDeleted,
                pCreatedAt, List.of(), pEditableUntil, ContentFormat.TEXT.name());
    }

    /**
     * Copies the comment with the last instant its author may edit it.
     * @param deadline end of the edit window, or null when there is no limit
     * @return the same comment with {@code editable_until}
     */
    public PostCommentResponse withEditableUntil(final Instant deadline) {
        return new PostCommentResponse(id, cohortId, postId, answerId, authorUserId, author, contentText, isHidden,
                isDeleted, createdAt, attachments, deadline, contentFormat);
    }

    /**
     * Copies the comment with attachments.
     * @param newAttachments attachments of this comment
     * @return the same comment with those attachments
     */
    public PostCommentResponse withAttachments(final List<PostAttachmentResponse> newAttachments) {
        return new PostCommentResponse(id, cohortId, postId, answerId, authorUserId, author, contentText, isHidden,
                isDeleted, createdAt, newAttachments == null ? List.of() : List.copyOf(newAttachments), editableUntil,
                contentFormat);
    }

    /**
     * Maps a stored comment; the author carries only the id until names are resolved.
     * @param entity persisted comment
     * @return the response item
     */
    public static PostCommentResponse from(final PostCommentEntity entity) {
        return new PostCommentResponse(entity.getId(), entity.getCohortId(), entity.getPostId(),
                entity.getAnswerId(), entity.getAuthorUserId(), new PostAuthorResponse(entity.getAuthorUserId()),
                entity.getContentText(), entity.isHidden(), entity.isDeleted(), entity.getCreatedAt(),
                List.of(), null, entity.getContentFormat());
    }

    /**
     * Copies the comment with its author's name taken from a resolved batch.
     * @param authors resolved authors by user id
     * @return the same comment with {@code author.display_name}
     */
    public PostCommentResponse withAuthorNames(final Map<UUID, PostAuthorResponse> authors) {
        return new PostCommentResponse(id, cohortId, postId, answerId, authorUserId,
                new PostAuthorResponse(authorUserId).named(authors), contentText, isHidden, isDeleted, createdAt,
                attachments, editableUntil, contentFormat);
    }
}
