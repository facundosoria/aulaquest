package com.utn.socialnotifications.chat.audio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One audio file uploaded for a chat channel.
 *
 * <p>The file lives outside the database; this row keeps the metadata and the storage key. The
 * message that uses it is optional until the caller sends the audio message.</p>
 */
@Entity
@Table(name = "chat_audio_attachment")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod"})
public class ChatAudioAttachment {

    /** Original filename length. */
    private static final int ORIGINAL_FILENAME_LENGTH = 255;

    /** MIME type length. */
    private static final int MIME_TYPE_LENGTH = 100;

    /** Identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Channel the file belongs to. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Person who uploaded it. */
    @Column(name = "uploader_id", nullable = false, updatable = false)
    private UUID uploaderId;

    /** Name inside the storage backend. */
    @Column(name = "storage_key", nullable = false, unique = true)
    private String storageKey;

    /** Original filename, for downloads. */
    @Column(name = "original_filename", length = ORIGINAL_FILENAME_LENGTH)
    private String originalFilename;

    /** MIME type. */
    @Column(name = "mime_type", nullable = false, length = MIME_TYPE_LENGTH)
    private String mimeType;

    /** Size in bytes. */
    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    /** Duration in milliseconds, when known. */
    @Column(name = "duration_ms")
    private Integer durationMs;

    /** Message that uses it, or null while it is only uploaded. */
    @Column(name = "message_id", unique = true)
    private UUID messageId;

    /** Upload instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Required by JPA. */
    protected ChatAudioAttachment() {
        // Required by JPA.
    }

    /**
     * Creates an uploaded attachment.
     *
     * @param attachmentId identifier.
     * @param attachmentChannelId channel.
     * @param attachmentUploaderId uploader.
     * @param attachmentStorageKey storage key.
     * @param attachmentOriginalFilename original filename.
     * @param attachmentMimeType MIME type.
     * @param attachmentSizeBytes size.
     * @param attachmentDurationMs duration.
     * @param attachmentCreatedAt upload instant.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatAudioAttachment(final UUID attachmentId, final UUID attachmentChannelId,
                               final UUID attachmentUploaderId, final String attachmentStorageKey,
                               final String attachmentOriginalFilename, final String attachmentMimeType,
                               final long attachmentSizeBytes, final Integer attachmentDurationMs,
                               final Instant attachmentCreatedAt) {
        this.id = attachmentId;
        this.channelId = attachmentChannelId;
        this.uploaderId = attachmentUploaderId;
        this.storageKey = attachmentStorageKey;
        this.originalFilename = attachmentOriginalFilename;
        this.mimeType = attachmentMimeType;
        this.sizeBytes = attachmentSizeBytes;
        this.durationMs = attachmentDurationMs;
        this.createdAt = attachmentCreatedAt;
    }

    /**
     * Links the attachment to the message that sends it.
     *
     * @param sentMessageId message identifier.
     */
    public void attachTo(final UUID sentMessageId) {
        this.messageId = sentMessageId;
    }

    /**
     * Links the attachment to its message and records the duration when the client sends it late.
     *
     * @param sentMessageId message identifier.
     * @param sentDurationMs duration, or null to keep the uploaded value.
     */
    public void attachTo(final UUID sentMessageId, final Integer sentDurationMs) {
        this.messageId = sentMessageId;
        if (sentDurationMs != null && sentDurationMs >= 0) {
            this.durationMs = sentDurationMs;
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getChannelId() {
        return channelId;
    }

    public UUID getUploaderId() {
        return uploaderId;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getMimeType() {
        return mimeType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public Integer getDurationMs() {
        return durationMs;
    }

    public UUID getMessageId() {
        return messageId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
