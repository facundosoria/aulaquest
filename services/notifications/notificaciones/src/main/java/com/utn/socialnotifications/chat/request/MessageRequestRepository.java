package com.utn.socialnotifications.chat.request;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Message requests.
 *
 * <p>The recipient sees a pending request whose first message moderation let through, or one that
 * was created without a first message. A request whose message is still being evaluated, or was
 * blocked, does not exist for them.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface MessageRequestRepository extends JpaRepository<MessageRequest, UUID> {

    /** Pending requests of one recipient and folder whose first message is visible or absent. */
    String VISIBLE_TO_RECIPIENT = """
            FROM MessageRequest r LEFT JOIN ChatMessage m ON m.id = r.firstMessageId
            WHERE (r.firstMessageId IS NULL
                   OR m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED)
              AND r.recipientId = :recipient
              AND r.status = com.utn.socialnotifications.chat.request.MessageRequestStatus.PENDING
            """;

    /**
     * Finds the request of a DIRECT room.
     *
     * @param channelId room identifier.
     * @return its request, if the room has one.
     */
    Optional<MessageRequest> findByChannelId(UUID channelId);

    /**
     * Finds, among the given rooms, the requests one person sent.
     *
     * @param requesterId person who asked.
     * @param channelIds rooms to look at.
     * @return the requests that person sent in those rooms.
     */
    List<MessageRequest> findByRequesterIdAndChannelIdIn(UUID requesterId, Collection<UUID> channelIds);

    /**
     * Finds the pending requests some people sent one recipient, under the rule of the recipient's folders:
     * a request whose first message is being evaluated or was blocked does not come back.
     *
     * @param recipient person who received them.
     * @param requesters people who may have asked.
     * @return the requests the recipient can see.
     */
    @Query("SELECT r " + VISIBLE_TO_RECIPIENT + " AND r.requesterId IN :requesters")
    List<MessageRequest> findVisibleToRecipientFrom(@Param("recipient") UUID recipient,
                                                    @Param("requesters") Collection<UUID> requesters);

    /**
     * Marks the request as notified only when it has never rung before.
     *
     * @param requestId request identifier.
     * @param at notification instant.
     * @return 1 when this caller marked it, 0 when another one already did.
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE MessageRequest r SET r.notifiedAt = :at WHERE r.id = :requestId AND r.notifiedAt IS NULL")
    int markNotified(@Param("requestId") UUID requestId, @Param("at") Instant at);

    /**
     * Lists the pending requests of one folder of a recipient, newest first.
     *
     * @param recipient person asked to accept.
     * @param folder inbox or spam.
     * @param pageable page to read; its sort is ignored.
     * @return one page of requests.
     */
    @Query(value = "SELECT r " + VISIBLE_TO_RECIPIENT + " AND r.folder = :folder ORDER BY r.requestedAt DESC, r.id",
            countQuery = "SELECT count(r) " + VISIBLE_TO_RECIPIENT + " AND r.folder = :folder")
    Page<MessageRequest> findVisibleToRecipient(@Param("recipient") UUID recipient,
                                                @Param("folder") MessageRequestFolder folder, Pageable pageable);

    /**
     * Counts the pending requests of a recipient per folder, for the badges.
     *
     * @param recipient person asked to accept.
     * @return one row per folder that has requests.
     */
    @Query("SELECT r.folder AS folder, count(r) AS total " + VISIBLE_TO_RECIPIENT + " GROUP BY r.folder")
    List<FolderCount> countVisibleToRecipient(@Param("recipient") UUID recipient);

    /**
     * Lists what a person asked and nobody accepted, newest first. A declined request is listed too, so
     * the requester can see the decline and the room is not left unnamed.
     *
     * @param requester person who wrote first.
     * @param pageable page to read; its sort is ignored.
     * @return one page of requests.
     */
    @Query(value = """
            SELECT r FROM MessageRequest r
            WHERE r.requesterId = :requester
              AND r.status <> com.utn.socialnotifications.chat.request.MessageRequestStatus.ACCEPTED
            ORDER BY r.requestedAt DESC, r.id
            """,
            countQuery = """
            SELECT count(r) FROM MessageRequest r
            WHERE r.requesterId = :requester
              AND r.status <> com.utn.socialnotifications.chat.request.MessageRequestStatus.ACCEPTED
            """)
    Page<MessageRequest> findWaitingFor(@Param("requester") UUID requester, Pageable pageable);

    /**
     * Pending requests in one folder.
     */
    interface FolderCount {

        /**
         * Returns the folder.
         *
         * @return the folder.
         */
        MessageRequestFolder getFolder();

        /**
         * Returns how many.
         *
         * @return the count.
         */
        long getTotal();
    }
}
