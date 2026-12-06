package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.ChatUnreadWindow;
import com.utn.socialnotifications.chat.model.ChatUnreadWindowId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Unread grouping windows.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChatUnreadWindowRepository extends JpaRepository<ChatUnreadWindow, ChatUnreadWindowId> {

    /**
     * Increments the fixed window already open for the pair.
     *
     * @param recipient_id recipient identifier.
     * @param channel_id channel identifier.
     * @param sender_id last sender identifier.
     * @return updated row count.
     */
    @Modifying
    @Query("""
            UPDATE ChatUnreadWindow window
            SET window.sender_id = :sender_id,
                window.unread_count = window.unread_count + 1
            WHERE window.recipient_id = :recipient_id AND window.channel_id = :channel_id
            """)
    int increment(@Param("recipient_id") UUID recipient_id,
                  @Param("channel_id") UUID channel_id,
                  @Param("sender_id") UUID sender_id);

    /**
     * Finds windows ready to close.
     *
     * @param now current timestamp.
     * @return expired windows.
     */
    @Query("""
            SELECT window FROM ChatUnreadWindow window
            WHERE window.expires_at <= :now
            """)
    List<ChatUnreadWindow> find_expired(@Param("now") Instant now);

    /**
     * Deletes the row if it still exists, so only one sweeper publishes it.
     *
     * @param recipient_id recipient identifier.
     * @param channel_id channel identifier.
     * @param now current timestamp.
     * @return deleted row count.
     */
    @Modifying
    @Query(value = """
            DELETE FROM chat_unread_window
            WHERE recipient_id = :recipient_id
              AND channel_id = :channel_id
              AND expires_at <= :now
            """, nativeQuery = true)
    int claim_expired(@Param("recipient_id") UUID recipient_id,
                      @Param("channel_id") UUID channel_id,
                      @Param("now") Instant now);

    /**
     * Cancels the open window for this recipient and channel.
     *
     * @param recipient_id recipient identifier.
     * @param channel_id channel identifier.
     * @return deleted row count.
     */
    @Modifying
    @Query(value = """
            DELETE FROM chat_unread_window
            WHERE recipient_id = :recipient_id
              AND channel_id = :channel_id
            """, nativeQuery = true)
    int delete_by_recipient_id_and_channel_id(@Param("recipient_id") UUID recipient_id,
                                              @Param("channel_id") UUID channel_id);
}
