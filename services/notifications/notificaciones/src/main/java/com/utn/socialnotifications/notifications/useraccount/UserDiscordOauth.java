package com.utn.socialnotifications.notifications.useraccount;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One-time OAuth state that binds a personal Discord account to a platform user.
 */
@Entity
@Table(name = "user_discord_oauth")
public class UserDiscordOauth {

    /** SHA-256 hex length. */
    public static final int HASH_LENGTH = 64;

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** User who asked to link Discord. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Hash of the OAuth state. The raw state is never stored. */
    @Column(name = "state_hash", nullable = false, length = HASH_LENGTH)
    private String stateHash;

    /** Moment after which the state must be ignored. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Moment the state was consumed or replaced. Null while it can still be used. */
    @Column(name = "used_at")
    private Instant usedAt;

    /**
     * Required by JPA.
     */
    protected UserDiscordOauth() {
        // Required by JPA.
    }

    /**
     * Creates an unused OAuth state.
     *
     * @param rowId row identifier.
     * @param ownerId user identifier.
     * @param hash SHA-256 hex of the raw state.
     * @param expires expiry.
     */
    public UserDiscordOauth(final UUID rowId, final UUID ownerId, final String hash, final Instant expires) {
        this.id = Objects.requireNonNull(rowId, "rowId is required");
        this.userId = Objects.requireNonNull(ownerId, "ownerId is required");
        this.stateHash = Objects.requireNonNull(hash, "hash is required");
        this.expiresAt = Objects.requireNonNull(expires, "expires is required");
    }

    /**
     * Gets the user who asked to link Discord.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the stored hash.
     *
     * @return SHA-256 hex of the raw state.
     */
    public String getStateHash() {
        return stateHash;
    }

    /**
     * Gets the expiry.
     *
     * @return moment the state stops being accepted.
     */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /**
     * Gets the moment the state was consumed.
     *
     * @return that moment, or null while the state can still be used.
     */
    public Instant getUsedAt() {
        return usedAt;
    }

    /**
     * Reports whether the state can still bind a Discord user.
     *
     * @param now current moment.
     * @return true when unused and not expired.
     */
    public boolean isUsable(final Instant now) {
        return usedAt == null && expiresAt != null && now != null && expiresAt.isAfter(now);
    }

    /**
     * Marks the state so it cannot bind another Discord user.
     *
     * @param when moment it was consumed or replaced.
     */
    public void markUsed(final Instant when) {
        this.usedAt = when;
    }
}
