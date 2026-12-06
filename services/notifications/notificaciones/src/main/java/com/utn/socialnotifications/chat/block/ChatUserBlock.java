package com.utn.socialnotifications.chat.block;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Directed peer block between students (HU-13 T01).
 *
 * <p>A block of A → B means "A blocked B". It does NOT imply B → A (BR-02).
 * There is at most one block row per ordered pair; blocking again reactivates it (BR-01).
 * Unblocking sets {@code active = false}.</p>
 */
@Entity
@Table(name = "chat_user_block")
@SuppressWarnings("PMD.CommentSize")
public class ChatUserBlock {

    /** Surrogate primary key. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** User who placed the block. */
    @Column(name = "blocker_id", nullable = false, updatable = false)
    private UUID blockerId;

    /** User who was blocked. */
    @Column(name = "blocked_id", nullable = false, updatable = false)
    private UUID blockedId;

    /** When the block was first created. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Whether the block is currently active. */
    @Column(name = "active", nullable = false)
    private boolean active;

    /** JPA. */
    protected ChatUserBlock() {
    }

    /**
     * Creates a new active block.
     *
     * @param rowId surrogate id.
     * @param blocker who places the block.
     * @param blocked who is blocked.
     * @param created creation timestamp.
     */
    public ChatUserBlock(final UUID rowId, final UUID blocker, final UUID blocked, final Instant created) {
        this.id = rowId;
        this.blockerId = blocker;
        this.blockedId = blocked;
        this.createdAt = created;
        this.active = true;
    }

    /**
     * Gets the surrogate id.
     *
     * @return surrogate id.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets who placed the block.
     *
     * @return blocker identifier.
     */
    public UUID getBlockerId() {
        return blockerId;
    }

    /**
     * Gets who is blocked.
     *
     * @return blocked identifier.
     */
    public UUID getBlockedId() {
        return blockedId;
    }

    /**
     * Gets when the block was created.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Returns whether the block is currently active.
     *
     * @return true when active.
     */
    public boolean isActive() {
        return active;
    }

    /** Deactivates the block (unblock). */
    public void deactivate() {
        this.active = false;
    }

    /** Reactivates the block (re-block). */
    public void activate() {
        this.active = true;
    }
}
