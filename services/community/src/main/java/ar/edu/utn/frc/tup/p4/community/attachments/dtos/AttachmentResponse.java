package ar.edu.utn.frc.tup.p4.community.attachments.dtos;

import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Adjunto registrado en una publicacion, respuesta o comentario.
 *
 * @param id identificador del adjunto
 * @param postId publicacion a la que pertenece
 * @param answerId respuesta a la que pertenece si corresponde
 * @param commentId comentario al que pertenece si corresponde
 * @param filename nombre original del archivo
 * @param fileSize tamano en bytes
 * @param contentType tipo MIME
 * @param createdAt instante del registro
 * @param previewUrl GET firmado para previsualizar imagenes, textos y pdf, null en otro caso
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record AttachmentResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("post_id") UUID postId,
        @JsonProperty("answer_id") UUID answerId,
        @JsonProperty("comment_id") UUID commentId,
        @JsonProperty("filename") String filename,
        @JsonProperty("file_size") long fileSize,
        @JsonProperty("content_type") String contentType,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("preview_url") String previewUrl
) {

    /**
     * Constructor de compatibilidad sin answerId ni commentId.
     *
     * @param pId identificador del adjunto
     * @param pPostId publicacion asociada
     * @param pFilename nombre del archivo
     * @param pFileSize tamaño en bytes
     * @param pContentType tipo MIME
     * @param pCreatedAt fecha de creacion
     */
    public AttachmentResponse(UUID pId, UUID pPostId, String pFilename, long pFileSize,
                              String pContentType, Instant pCreatedAt) {
        this(pId, pPostId, null, null, pFilename, pFileSize, pContentType, pCreatedAt, null);
    }

    /**
     * Mapea un adjunto persistido.
     *
     * @param entity adjunto guardado
     * @return la respuesta
     */
    public static AttachmentResponse from(final AttachmentEntity entity) {
        return from(entity, null);
    }

    /**
     * Mapea un adjunto persistido con su URL de preview.
     *
     * @param entity adjunto guardado
     * @param previewUrl GET firmado para previsualizar, o null si no tiene preview
     * @return la respuesta
     */
    public static AttachmentResponse from(final AttachmentEntity entity, final String previewUrl) {
        return new AttachmentResponse(entity.getId(), entity.getPostId(),
                entity.getAnswerId(), entity.getCommentId(),
                entity.getFilename(), entity.getFileSize(), entity.getContentType(),
                entity.getCreatedAt(), previewUrl);
    }
}
