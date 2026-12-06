package ar.edu.utn.frc.tup.p4.community.attachments.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/**
 * Entidad JPA correspondiente a la tabla post_attachments.
 */
@Entity
@Table(name = "post_attachments")
@Getter
@Setter
@SuppressWarnings("PMD.CommentSize")
public class AttachmentEntity {

    /** Identificador unico del adjunto. */
    @Id
    private UUID id;

    /** Identificador de la publicacion asociada. */
    @Column(name = "post_id", nullable = false)
    private UUID postId;

    /** Identificador de la respuesta asociada si corresponde. */
    @Column(name = "answer_id")
    private UUID answerId;

    /** Identificador del comentario asociado si corresponde. */
    @Column(name = "comment_id")
    private UUID commentId;

    /** Nombre original del archivo adjunto. */
    @Column(name = "filename", nullable = false)
    private String filename;

    /** Tamano del archivo en bytes. */
    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    /** Tipo MIME de contenido. */
    @Column(name = "content_type", nullable = false)
    private String contentType;

    /** Clave de objeto en el bucket S3. */
    @Column(name = "s3_object_key", nullable = false)
    private String s3ObjectKey;

    /** Identificador del usuario que subio el adjunto. */
    @Column(name = "uploaded_by_user_id", nullable = false)
    private UUID uploadedByUserId;

    /** Fecha y hora de creacion del registro. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Constructor por defecto requerido por JPA.
     */
    public AttachmentEntity() {
        // Constructor vacio requerido por JPA
    }

    /**
     * Constructor con atributos principales.
     *
     * @param pId identificador unico del adjunto
     * @param pPostId identificador de la publicacion asociada
     * @param pFilename nombre original del archivo
     * @param pFileSize tamaño del archivo en bytes
     * @param pContentType tipo MIME del archivo
     * @param pS3ObjectKey clave del objeto dentro del bucket S3
     * @param pUploadedByUserId identificador del usuario que subio el adjunto
     */
     public AttachmentEntity(UUID pId, UUID pPostId, String pFilename,
                             Long pFileSize, String pContentType,
                             String pS3ObjectKey, UUID pUploadedByUserId) {
        this.id = pId;
        this.postId = pPostId;
        this.filename = pFilename;
        this.fileSize = pFileSize;
        this.contentType = pContentType;
        this.s3ObjectKey = pS3ObjectKey;
        this.uploadedByUserId = pUploadedByUserId;
        this.createdAt = Instant.now();
    }
}
