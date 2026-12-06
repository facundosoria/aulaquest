package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentRevisionEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * One earlier version of a post, an answer or a comment.
 * @param id revision identifier
 * @param targetType POST, ANSWER or COMMENT
 * @param targetId identifier of the edited content
 * @param previousTitle title before the edit; null for answers and comments
 * @param previousContent body before the edit, written in {@code previousContentFormat}
 * @param editorUserId user who made the edit
 * @param editedAt instant of the edit
 * @param previousContentFormat format of the body before the edit: MARKDOWN, HTML or TEXT
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ContentRevisionItemResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("target_type") String targetType,
        @JsonProperty("target_id") UUID targetId,
        @JsonProperty("previous_title") String previousTitle,
        @JsonProperty("previous_content") String previousContent,
        @JsonProperty("editor_user_id") UUID editorUserId,
        @JsonProperty("edited_at") Instant editedAt,
        @JsonProperty("previous_content_format") String previousContentFormat
) {

    /**
     * Item for a revision whose body was Markdown.
     *
     * @param pId revision identifier
     * @param pTargetType POST, ANSWER or COMMENT
     * @param pTargetId identifier of the edited content
     * @param pPreviousTitle title before the edit
     * @param pPreviousContent body before the edit
     * @param pEditorUserId user who made the edit
     * @param pEditedAt instant of the edit
     */
    public ContentRevisionItemResponse(final UUID pId, final String pTargetType, final UUID pTargetId,
                                       final String pPreviousTitle, final String pPreviousContent,
                                       final UUID pEditorUserId, final Instant pEditedAt) {
        this(pId, pTargetType, pTargetId, pPreviousTitle, pPreviousContent, pEditorUserId, pEditedAt, "MARKDOWN");
    }

    /**
     * Maps a stored revision.
     * @param entity persisted revision
     * @return the response item
     */
    public static ContentRevisionItemResponse from(final ContentRevisionEntity entity) {
        return new ContentRevisionItemResponse(entity.getId(), entity.getTargetType(), entity.getTargetId(),
                entity.getPreviousTitle(), entity.getPreviousContent(), entity.getEditorUserId(),
                entity.getEditedAt(), entity.getPreviousContentFormat());
    }
}
