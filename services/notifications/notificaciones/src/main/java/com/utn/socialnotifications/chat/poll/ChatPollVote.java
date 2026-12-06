package com.utn.socialnotifications.chat.poll;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One option selected by one voter in one poll.
 */
@Entity
@Table(name = "chat_poll_vote")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod"})
public class ChatPollVote {

    /** Identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Poll. */
    @Column(name = "poll_id", nullable = false, updatable = false)
    private UUID pollId;

    /** Selected option. */
    @Column(name = "option_id", nullable = false, updatable = false)
    private UUID optionId;

    /** Voter. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** When this selection was last written. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Required by JPA. */
    protected ChatPollVote() {
        // Required by JPA.
    }

    /**
     * Creates a vote row.
     *
     * @param voteId identifier.
     * @param votePollId poll.
     * @param voteOptionId option.
     * @param voteUserId voter.
     * @param voteUpdatedAt instant.
     */
    public ChatPollVote(final UUID voteId, final UUID votePollId, final UUID voteOptionId,
                        final UUID voteUserId, final Instant voteUpdatedAt) {
        this.id = voteId;
        this.pollId = votePollId;
        this.optionId = voteOptionId;
        this.userId = voteUserId;
        this.updatedAt = voteUpdatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPollId() {
        return pollId;
    }

    public UUID getOptionId() {
        return optionId;
    }

    public UUID getUserId() {
        return userId;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
