package com.utn.socialnotifications.chat.poll;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * One option of a poll.
 */
@Entity
@Table(name = "chat_poll_option")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod"})
public class ChatPollOption {

    /** Option label length. */
    private static final int LABEL_LENGTH = 500;

    /** Identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Poll it belongs to. */
    @Column(name = "poll_id", nullable = false, updatable = false)
    private UUID pollId;

    /** Display order. */
    @Column(name = "position", nullable = false)
    private int position;

    /** Option text. */
    @Column(name = "label", nullable = false, length = LABEL_LENGTH)
    private String label;

    /** Required by JPA. */
    protected ChatPollOption() {
        // Required by JPA.
    }

    /**
     * Creates an option.
     *
     * @param optionId identifier.
     * @param optionPollId poll.
     * @param optionPosition order.
     * @param optionLabel text.
     */
    public ChatPollOption(final UUID optionId, final UUID optionPollId, final int optionPosition,
                          final String optionLabel) {
        this.id = optionId;
        this.pollId = optionPollId;
        this.position = optionPosition;
        this.label = optionLabel;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPollId() {
        return pollId;
    }

    public int getPosition() {
        return position;
    }

    public String getLabel() {
        return label;
    }
}
