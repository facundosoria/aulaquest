package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.IdempotentOperation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Issue #180: an {@code Idempotency-Key} claimed by a creation, with the fingerprint of its request and the
 * response it produced.
 *
 * <p>The row is always inserted, never merged: {@link #isNew()} is {@code true} until it is persisted or loaded,
 * so a concurrent twin collides with the primary key instead of overwriting the first claim.</p>
 */
@Entity
@Table(name = "request_idempotency", schema = "teoricos")
@IdClass(RequestIdempotencyEntity.Key.class)
@Getter
@NoArgsConstructor
public class RequestIdempotencyEntity extends SoftDeletable implements Persistable<RequestIdempotencyEntity.Key> {

    /** Length of the caller id, the same as the author columns. */
    private static final int PRINCIPAL_LENGTH = 64;
    /** Length of the operation name. */
    private static final int OPERATION_LENGTH = 32;
    /** Longest accepted key. */
    private static final int KEY_LENGTH = 128;
    /** Length of a hexadecimal SHA-256. */
    private static final int FINGERPRINT_LENGTH = 64;

    /** HU112: the organization of the caller. */
    @Id
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The caller that sent the key. */
    @Id
    @Column(name = "principal_id", nullable = false, updatable = false, length = PRINCIPAL_LENGTH)
    private String principalId;

    /** The endpoint the key belongs to. */
    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "operation", nullable = false, updatable = false, length = OPERATION_LENGTH)
    private IdempotentOperation operation;

    /** The {@code Idempotency-Key} header. */
    @Id
    @Column(name = "idempotency_key", nullable = false, updatable = false, length = KEY_LENGTH)
    private String idempotencyKey;

    /** SHA-256 of the canonical request. */
    @Column(name = "request_fingerprint", nullable = false, updatable = false, length = FINGERPRINT_LENGTH)
    private String requestFingerprint;

    /** HTTP status of the original response; {@code null} until the creation finishes. */
    @Column(name = "response_status")
    private Integer responseStatus;

    /** Body of the original response; {@code null} until the creation finishes. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_body")
    private String responseBody;

    /** When the key was claimed. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Whether the row still has to be inserted. */
    @Transient
    private boolean fresh;

    /**
     * Claims a key before the creation runs.
     *
     * @param key         the composite key
     * @param fingerprint SHA-256 of the canonical request
     * @param claimedAt   when the key was claimed
     */
    public RequestIdempotencyEntity(final Key key, final String fingerprint, final Instant claimedAt) {
        super();
        this.organizationId = key.organizationId();
        this.principalId = key.principalId();
        this.operation = key.operation();
        this.idempotencyKey = key.idempotencyKey();
        this.requestFingerprint = fingerprint;
        this.createdAt = claimedAt;
        this.fresh = true;
    }

    /**
     * Stores the response the creation produced, to replay it.
     *
     * @param status the HTTP status
     * @param body   the response as JSON
     */
    public void complete(final int status, final String body) {
        this.responseStatus = status;
        this.responseBody = body;
    }

    /**
     * The composite key of the row.
     *
     * @return the key
     */
    @Override
    public final Key getId() {
        return new Key(organizationId, principalId, operation, idempotencyKey);
    }

    /**
     * Whether Spring Data has to insert the row instead of merging it.
     *
     * @return {@code true} until the row is persisted or loaded
     */
    @Override
    public final boolean isNew() {
        return fresh;
    }

    /** Once inserted or read, the row is updated and never inserted again. */
    @PostPersist
    @PostLoad
    void markStored() {
        this.fresh = false;
    }

    /**
     * The composite key: the key is scoped per organization, caller and endpoint.
     *
     * @param organizationId HU112: the organization of the caller
     * @param principalId    the caller
     * @param operation      the endpoint
     * @param idempotencyKey the header value
     */
    public record Key(UUID organizationId, String principalId, IdempotentOperation operation, String idempotencyKey)
            implements Serializable {
    }
}
