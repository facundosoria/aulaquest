package com.utn.socialnotifications.chat.teacher.broadcast;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Persisted broadcast batch used for idempotency across restarts and replicas.
 */
@Entity
@Table(name = "teacher_broadcast_batch")
@SuppressWarnings("PMD.CommentSize")
public class TeacherBroadcastBatch {

    /** Client batch identifier column length. */
    private static final int BATCH_ID_LENGTH = 120;

    /** Surrogate primary key. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Teacher who sent the batch. */
    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    /** Client batch identifier, unique per teacher. */
    @Column(name = "batch_id", nullable = false, updatable = false, length = BATCH_ID_LENGTH)
    private String batchId;

    /** Serialized {@link BroadcastBatchResponse}, stored as PostgreSQL TEXT. */
    @Column(name = "response_json", nullable = false, columnDefinition = "TEXT")
    private String responseJson;

    /** When the batch was first stored. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** When the stored response may be forgotten. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** JPA. */
    protected TeacherBroadcastBatch() {
    }

    /**
     * Creates a stored batch.
     *
     * @param rowId surrogate id.
     * @param teacher teacher who sent it.
     * @param clientBatchId client batch identifier.
     * @param json serialized response.
     * @param storedAt creation time.
     * @param expiry when it expires.
     */
    public TeacherBroadcastBatch(final UUID rowId, final UUID teacher, final String clientBatchId,
                                 final String json, final Instant storedAt, final Instant expiry) {
        this.id = rowId;
        this.teacherId = teacher;
        this.batchId = clientBatchId;
        this.responseJson = json;
        this.createdAt = storedAt;
        this.expiresAt = expiry;
    }

    /**
     * @return whether the stored response is still valid.
     * @param now current time.
     */
    public boolean isValidAt(final Instant now) {
        return expiresAt.isAfter(now);
    }

    /** @return serialized response. */
    public String getResponseJson() {
        return responseJson;
    }
}
