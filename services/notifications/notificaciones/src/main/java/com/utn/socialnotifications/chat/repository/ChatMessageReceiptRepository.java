package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.ChatMessageReceipt;
import com.utn.socialnotifications.chat.model.ChatMessageReceiptId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Delivery and read receipts.
 *
 * <p>This is where the unread counter comes from. The Redis layer caches it, and these queries are
 * what let it be rebuilt from scratch after Redis is emptied, so the number a person sees is never
 * wrong — only sometimes slower to produce.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChatMessageReceiptRepository
        extends JpaRepository<ChatMessageReceipt, ChatMessageReceiptId> {

    /**
     * Counts what a person has not read, per channel: the shape the live counter caches. Only the
     * channels they can still clear count: they are an active member and it was not archived.
     *
     * @param userId user identifier.
     * @return one row per channel with unread messages.
     */
    @Query("""
            SELECT m.channelId AS channelId, count(r) AS unread
            FROM ChatMessageReceipt r
            JOIN ChatMessage m ON m.id = r.messageId
            WHERE r.userId = :userId AND r.readAt IS NULL
              AND EXISTS (SELECT 1 FROM ChatChannelMember mem, ChatChannel c
                          WHERE mem.channelId = m.channelId AND c.id = m.channelId
                            AND mem.userId = :userId AND mem.leftAt IS NULL AND c.archivedAt IS NULL)
            GROUP BY m.channelId
            """)
    List<UnreadByChannel> countUnreadByChannel(@Param("userId") UUID userId);

    /**
     * Unread receipts of one person in one channel, so a read can close them together.
     *
     * @param userId reader.
     * @param channelId channel just read.
     * @return receipts still unread.
     */
    @Query("""
            SELECT r
            FROM ChatMessageReceipt r
            JOIN ChatMessage m ON m.id = r.messageId
            WHERE r.userId = :userId AND m.channelId = :channelId AND r.readAt IS NULL
            """)
    List<ChatMessageReceipt> findUnreadInChannel(@Param("userId") UUID userId,
                                                  @Param("channelId") UUID channelId);

    /**
     * Lists the receipts of a message, to derive its delivery state.
     *
     * @param messageId message identifier.
     * @return receipts of that message.
     */
    List<ChatMessageReceipt> findByMessageId(UUID messageId);

    /**
     * Last read instant of each person in one channel.
     *
     * @param channelId channel identifier.
     * @return one row per person with at least one read receipt.
     */
    @Query("""
            SELECT r.userId AS userId, MAX(r.readAt) AS lastReadAt
            FROM ChatMessageReceipt r
            JOIN ChatMessage m ON m.id = r.messageId
            WHERE m.channelId = :channelId AND r.readAt IS NOT NULL
            GROUP BY r.userId
            """)
    List<MemberReadState> findLastReadByChannel(@Param("channelId") UUID channelId);

    /**
     * Last read instant of a set of people in one channel.
     *
     * @param channelId channel identifier.
     * @param userIds people in the page.
     * @return one row per person with at least one read receipt.
     */
    @Query("""
            SELECT r.userId AS userId, MAX(r.readAt) AS lastReadAt
            FROM ChatMessageReceipt r
            JOIN ChatMessage m ON m.id = r.messageId
            WHERE m.channelId = :channelId AND r.userId IN :userIds AND r.readAt IS NOT NULL
            GROUP BY r.userId
            """)
    List<MemberReadState> findLastReadByChannelAndUserIds(@Param("channelId") UUID channelId,
                                                         @Param("userIds") Collection<UUID> userIds);

    /**
     * Last read instant of one person in one channel.
     */
    interface MemberReadState {

        /**
         * Gets the person.
         *
         * @return user identifier.
         */
        UUID getUserId();

        /**
         * Gets the last read instant.
         *
         * @return instant.
         */
        java.time.Instant getLastReadAt();
    }

    /**
     * Finds one recipient's receipt.
     *
     * @param messageId message identifier.
     * @param userId recipient identifier.
     * @return the receipt, if it exists.
     */
    Optional<ChatMessageReceipt> findByMessageIdAndUserId(UUID messageId, UUID userId);

    /**
     * Unread messages of one channel for one person.
     */
    interface UnreadByChannel {

        /**
         * Gets the channel.
         *
         * @return channel identifier.
         */
        UUID getChannelId();

        /**
         * Gets how many messages are unread there.
         *
         * @return unread count.
         */
        long getUnread();
    }
}
