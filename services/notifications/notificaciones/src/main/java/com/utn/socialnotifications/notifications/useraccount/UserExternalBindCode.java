package com.utn.socialnotifications.notifications.useraccount;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One-time bind code to link a personal Telegram account to an institutional user.
 */
@Entity
@Table(name = "user_external_bind_code")
public class UserExternalBindCode {

    /** SHA-256 hex length. */
    public static final int HASH_LENGTH = 64;

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** User who requested the bind code. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** SHA-256 hash of the one-time code. The raw token is never stored. */
    @Column(name = "code_hash", nullable = false, length = HASH_LENGTH)
    private String codeHash;

    /** Moment after which the code expires. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Moment the code was used or invalidated. Null while usable. */
    @Column(name = "used_at")
    private Instant usedAt;

    /**
     * Required by JPA.
     */
    protected UserExternalBindCode() {
        // Required by JPA.
    }

    /**
     * Creates an unused bind code.
     *
     * @param rowId row identifier.
     * @param targetUserId user identifier.
     * @param hash SHA-256 hash of the raw token.
     * @param expiry moment the code expires.
     */
    public UserExternalBindCode(final UUID rowId, final UUID targetUserId,
                               final String hash, final Instant expiry) {
        this.id = Objects.requireNonNull(rowId, "id is required");
        this.userId = Objects.requireNonNull(targetUserId, "targetUserId is required");
        this.codeHash = Objects.requireNonNull(hash, "hash is required");
        this.expiresAt = Objects.requireNonNull(expiry, "expiry is required");
    }

    /**
     * Returns the row id.
     *
     * @return row id.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Returns the target user id.
     *
     * @return user id.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Returns the SHA-256 hash.
     *
     * @return code hash.
     */
    public String getCodeHash() {
        return codeHash;
    }

    /**
     * Returns the expiration moment.
     *
     * @return expiresAt.
     */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /**
     * Returns the moment the code was used.
     *
     * @return usedAt.
     */
    public Instant getUsedAt() {
        return usedAt;
    }

    /**
     * Marks the code as consumed or superseded.
     *
     * @param moment timestamp of use.
     */
    public void markUsed(final Instant moment) {
        this.usedAt = moment;
    }

    /**
     * Reports whether the code is still valid.
     *
     * @param now current moment.
     * @return true when unused and not expired.
     */
    public boolean isUsable(final Instant now) {
        return usedAt == null && expiresAt.isAfter(now);
    }
}
