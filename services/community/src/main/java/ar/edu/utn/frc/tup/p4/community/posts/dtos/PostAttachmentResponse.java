package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Representation of an attachment metadata linked to a post, answer, or comment.
 *
 * @param id unique identifier of the attachment
 * @param postId associated post identifier
 * @param answerId associated answer identifier, or null
 * @param commentId associated comment identifier, or null
 * @param filename original file name
 * @param fileSize file size in bytes
 * @param contentType MIME type of the attachment
 * @param uploadedByUserId user who uploaded the attachment
 * @param createdAt creation timestamp
 * @param previewUrl presigned GET for images, text files, or pdf, null otherwise
 */
@SuppressWarnings("PMD.CommentSize")
public record PostAttachmentResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("post_id") UUID postId,
        @JsonProperty("answer_id") UUID answerId,
        @JsonProperty("comment_id") UUID commentId,
        @JsonProperty("filename") String filename,
        @JsonProperty("file_size") Long fileSize,
        @JsonProperty("content_type") String contentType,
        @JsonProperty("uploaded_by_user_id") UUID uploadedByUserId,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("preview_url") String previewUrl
) {

    /**
     * Constructor for post-level attachments backwards compatibility.
     *
     * @param pId unique identifier of the attachment
     * @param pPostId associated post identifier
     * @param pFilename original file name
     * @param pFileSize file size in bytes
     * @param pContentType MIME type of the attachment
     * @param pUploadedByUserId user who uploaded the attachment
     * @param pCreatedAt creation timestamp
     * @param pPreviewUrl presigned GET for images and text files, null otherwise
     */
    public PostAttachmentResponse(UUID pId, UUID pPostId, String pFilename, Long pFileSize,
                                  String pContentType, UUID pUploadedByUserId, Instant pCreatedAt,
                                  String pPreviewUrl) {
        this(pId, pPostId, null, null, pFilename, pFileSize, pContentType, pUploadedByUserId, pCreatedAt, pPreviewUrl);
    }
}
