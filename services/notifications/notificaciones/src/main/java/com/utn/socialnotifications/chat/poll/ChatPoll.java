package com.utn.socialnotifications.chat.poll;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A poll attached to one message of a course group channel.
 */
@Entity
@Table(name = "chat_poll")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod", "checkstyle:ParameterNumber"})
public class ChatPoll {

    /** Status column length. */
    private static final int STATUS_LENGTH = 20;

    /** Question column length. */
    private static final int QUESTION_LENGTH = 2000;

    /** Identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Message that carries the question. */
    @Column(name = "message_id", nullable = false, updatable = false, unique = true)
    private UUID messageId;

    /** Channel of the message. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Member who created it. */
    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    /** Question shown above the options. */
    @Column(name = "question", nullable = false, length = QUESTION_LENGTH)
    private String question;

    /** Single or multiple selection. */
    @Enumerated(EnumType.STRING)
    @Column(name = "selection_mode", nullable = false, length = STATUS_LENGTH)
    private ChatSelectionMode selectionMode;

    /** Maximum options a voter may select. */
    @Column(name = "max_selections", nullable = false)
    private int maxSelections;

    /** Lifecycle state. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private ChatPollStatus status;

    /** Creation instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Close instant, or null while open. */
    @Column(name = "closed_at")
    private Instant closedAt;

    /** Required by JPA. */
    protected ChatPoll() {
        // Required by JPA.
    }

    /**
     * Creates an open poll.
     *
     * @param pollId identifier.
     * @param pollMessageId message carrying the question.
     * @param pollChannelId channel.
     * @param pollCreatorId creator.
     * @param pollQuestion question.
     * @param mode selection mode.
     * @param maximum maximum selections.
     * @param pollCreatedAt creation instant.
     */
    public ChatPoll(final UUID pollId, final UUID pollMessageId, final UUID pollChannelId,
                    final UUID pollCreatorId, final String pollQuestion, final ChatSelectionMode mode,
                    final int maximum, final Instant pollCreatedAt) {
        this.id = pollId;
        this.messageId = pollMessageId;
        this.channelId = pollChannelId;
        this.creatorId = pollCreatorId;
        this.question = pollQuestion;
        this.selectionMode = mode;
        this.maxSelections = maximum;
        this.status = ChatPollStatus.OPEN;
        this.createdAt = pollCreatedAt;
    }

    /**
     * Closes the poll.
     *
     * @param at close instant.
     */
    public void close(final Instant at) {
        if (this.status == ChatPollStatus.OPEN) {
            this.status = ChatPollStatus.CLOSED;
            this.closedAt = at;
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getMessageId() {
        return messageId;
    }

    public UUID getChannelId() {
        return channelId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getQuestion() {
        return question;
    }

    public ChatSelectionMode getSelectionMode() {
        return selectionMode;
    }

    public int getMaxSelections() {
        return maxSelections;
    }

    public ChatPollStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }
}
