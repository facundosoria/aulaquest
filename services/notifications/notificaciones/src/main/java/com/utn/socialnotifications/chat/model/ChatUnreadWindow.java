package com.utn.socialnotifications.chat.model;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Durable grouping window for unread chat notifications.
 */
@Entity
@Table(name = "chat_unread_window")
@IdClass(ChatUnreadWindowId.class)
@SuppressWarnings("PMD.CommentSize")
public class ChatUnreadWindow {

    /** Enum column length. */
    private static final int ENUM_LENGTH = 40;

    /** Recipient whose notification is being grouped. */
    @Id
    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipient_id;

    /** Conversation/channel being grouped. */
    @Id
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channel_id;

    /** Last sender seen in the window. */
    @Column(name = "sender_id", nullable = false)
    private UUID sender_id;

    /** Kind copied from the channel while it still exists. */
    @Enumerated(EnumType.STRING)
    @Column(name = "room_kind", nullable = false, length = ENUM_LENGTH)
    private RoomKind room_kind;

    /** Number of unread messages accumulated. */
    @Column(name = "unread_count", nullable = false)
    private int unread_count;

    /** First message time of the window. */
    @Column(name = "window_started_at", nullable = false, updatable = false)
    private Instant window_started_at;

    /** When the sweep may close the window. */
    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expires_at;

    /**
     * Required by JPA.
     */
    protected ChatUnreadWindow() {
        // Required by JPA.
    }

    /**
     * Creates a new unread window.
     *
     * @param recipient_id_value notification recipient.
     * @param channel_id_value conversation identifier.
     * @param sender_id_value last sender identifier.
     * @param room_kind_value channel kind.
     * @param window_started_at_value first message timestamp.
     * @param expires_at_value expiry timestamp.
     */
    public ChatUnreadWindow(final UUID recipient_id_value,
                              final UUID channel_id_value,
                              final UUID sender_id_value,
                              final RoomKind room_kind_value,
                              final Instant window_started_at_value,
                              final Instant expires_at_value) {
        this.recipient_id = recipient_id_value;
        this.channel_id = channel_id_value;
        this.sender_id = sender_id_value;
        this.room_kind = room_kind_value;
        this.unread_count = 1;
        this.window_started_at = window_started_at_value;
        this.expires_at = expires_at_value;
    }

    /**
     * Gets the recipient identifier.
     *
     * @return recipient identifier.
     */
    public UUID get_recipient_id() {
        return recipient_id;
    }

    /**
     * Gets the channel identifier.
     *
     * @return channel identifier.
     */
    public UUID get_channel_id() {
        return channel_id;
    }

    /**
     * Gets the last sender identifier.
     *
     * @return last sender identifier.
     */
    public UUID get_sender_id() {
        return sender_id;
    }

    /**
     * Gets the room kind.
     *
     * @return room kind.
     */
    public RoomKind get_room_kind() {
        return room_kind;
    }

    /**
     * Gets the unread count.
     *
     * @return unread count.
     */
    public int get_unread_count() {
        return unread_count;
    }

    /**
     * Gets the window start time.
     *
     * @return window start time.
     */
    public Instant get_window_started_at() {
        return window_started_at;
    }

    /**
     * Gets the expiry time.
     *
     * @return expiry time.
     */
    public Instant get_expires_at() {
        return expires_at;
    }
}
