package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Messages.
 *
 * <p>History is read by keyset pagination, not by offset: the query asks for the newest messages
 * older than the cursor the client last saw, so page 200 of a busy channel costs the same as page
 * one. It rides the {@code (channel_id, created_at)} index.</p>
 */
// AvoidDuplicateLiterals is suppressed for the @Param names: "userId" is the binding name of the
// JPQL parameter, so every query that filters by the caller has to spell it the same way.
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {

    /**
     * Reads, for each room, when its newest message that every member can read was written.
     * Held or blocked messages do not count. A room without such a message has no row. It rides the
     * {@code (channel_id, created_at)} index.
     *
     * @param channelIds rooms to look at.
     * @return one row per room that has a visible message.
     */
    @Query("""
            SELECT new com.utn.socialnotifications.chat.repository.ChannelLastMessage(m.channelId, MAX(m.createdAt))
            FROM ChatMessage m
            WHERE m.channelId IN :channelIds
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                  )
            GROUP BY m.channelId
            """)
    List<ChannelLastMessage> findLastMessageTimes(@Param("channelIds") Collection<UUID> channelIds);

    /**
     * Finds the bounded context immediately preceding an agent mention.
     *
     * @param channelId channel identifier.
     * @param createdAt instant of the mention.
     * @param messageId mention itself, excluded from the context.
     * @param limit maximum number of previous messages.
     * @return previous allowed messages, newest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId AND m.createdAt < :createdAt
              AND m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
              AND m.id <> :messageId
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findRecentBefore(@Param("channelId") UUID channelId,
                                       @Param("createdAt") Instant createdAt,
                                       @Param("messageId") UUID messageId,
                                       Limit limit);

    /**
     * Finds the original user message for an agent invocation.
     *
     * @param invocationId invocation identifier.
     * @param authorType author type to match.
     * @return the first matching message, if any.
     */
    Optional<ChatMessage> findFirstByInvocationIdAndAuthorType(
            UUID invocationId, com.utn.socialnotifications.chat.model.AuthorType authorType);

    /**
     * Mentions still waiting for the agent, inside a bounded window so a restart does not replay history.
     *
     * @param since oldest created_at to consider.
     * @param before newest created_at to consider (typically now minus the timeout).
     * @param max maximum rows this tick.
     * @return waiting user mentions, oldest first.
     */
    @Query(value = """
            SELECT * FROM chat_message
            WHERE invocation_id IS NOT NULL
              AND agent_resolved_at IS NULL
              AND author_type = 'USER'
              AND moderation_status = 'ALLOWED'
              AND created_at >= :since
              AND created_at < :before
            ORDER BY created_at ASC
            LIMIT :max
            """, nativeQuery = true)
    List<ChatMessage> findAwaitedAgentMentions(@Param("since") Instant since,
                                               @Param("before") Instant before,
                                               @Param("max") int max);

    /**
     * Claims the wait of an invocation. Returns 1 only for the first replica or event that marks it.
     *
     * @param invocationId mention invocation.
     * @param at when the wait ended.
     * @return 1 when this call claimed the wait, 0 when it was already resolved.
     */
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE chat_message
            SET agent_resolved_at = :at
            WHERE invocation_id = :invocationId
              AND author_type = 'USER'
              AND agent_resolved_at IS NULL
            """, nativeQuery = true)
    int endAgentWait(@Param("invocationId") UUID invocationId, @Param("at") Instant at);

    /**
     * Answers whether a channel already has a message written with a given author role. Used by the
     * asymmetric teacher-student rule: a student may only reply after the teacher wrote (HU3/4, T04).
     *
     * @param channelId channel identifier.
     * @param authorRole role to look for.
     * @return true when at least one message has that author role.
     */
    boolean existsByChannelIdAndAuthorRole(UUID channelId, AuthorRole authorRole);

    /**
     * Reads a page of history for a caller who must be an active member of the channel.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param before cursor: only messages older than this timestamp. Null for the first page.
     * @param limit how many messages to return.
     * @return messages, newest first.
     */
    default List<ChatMessage> findHistoryPage(UUID channelId, UUID userId, Instant before, Limit limit) {
        if (before == null) {
            return findFirstHistoryPage(channelId, userId, limit);
        }
        return findHistoryPageBefore(channelId, userId, before, limit);
    }

    /**
     * Reads the newest page of a channel's history.
     *
     * <p>Separate from the cursor query rather than one query with {@code :before IS NULL OR ...}:
     * PostgreSQL cannot infer the type of a parameter that only ever appears in an IS NULL test, and
     * the planner has to produce one plan that fits both cases, which is worse than two plans that
     * each fit one.</p>
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param limit how many messages to return.
     * @return newest messages first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findFirstHistoryPage(@Param("channelId") UUID channelId,
                                           @Param("userId") UUID userId,
                                           Limit limit);

    /**
     * Reads the page of history older than a cursor.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param before only messages older than this timestamp.
     * @param limit how many messages to return.
     * @return messages older than the cursor, newest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
              AND m.createdAt < :before
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findHistoryPageBefore(@Param("channelId") UUID channelId,
                                            @Param("userId") UUID userId,
                                            @Param("before") Instant before,
                                            Limit limit);

    /**
     * Reads a page of history for a caller who must be an active member of the channel, hiding messages
     * sent before the caller's clear mark (HU-10 T02, BR-03).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param clearedAt lower bound: only messages strictly after this instant are returned.
     * @param before cursor: only messages older than this timestamp. Null for the first page.
     * @param limit how many messages to return.
     * @return messages, newest first, all after clearedAt.
     */
    default List<ChatMessage> findHistoryPageFiltered(UUID channelId, UUID userId, Instant clearedAt,
                                                      Instant before, Limit limit) {
        if (before == null) {
            return findFirstHistoryPageFiltered(channelId, userId, clearedAt, limit);
        }
        return findHistoryPageBeforeFiltered(channelId, userId, clearedAt, before, limit);
    }

    /**
     * Reads the newest page of a channel's history after the caller's clear mark (HU-10 T02).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param clearedAt lower bound: only messages strictly after this instant.
     * @param limit how many messages to return.
     * @return newest messages first, all after clearedAt.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
              AND m.createdAt > :clearedAt
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findFirstHistoryPageFiltered(@Param("channelId") UUID channelId,
                                                   @Param("userId") UUID userId,
                                                   @Param("clearedAt") Instant clearedAt,
                                                   Limit limit);

    /**
     * Reads the page of history older than a cursor after the caller's clear mark (HU-10 T02).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param clearedAt lower bound: only messages strictly after this instant.
     * @param before cursor: only messages older than this timestamp.
     * @param limit how many messages to return.
     * @return messages older than before and after clearedAt, newest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
              AND m.createdAt > :clearedAt
              AND m.createdAt < :before
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findHistoryPageBeforeFiltered(@Param("channelId") UUID channelId,
                                                    @Param("userId") UUID userId,
                                                    @Param("clearedAt") Instant clearedAt,
                                                    @Param("before") Instant before,
                                                    Limit limit);

    /**
     * Reads a page of history for a retained channel where access is authorized by academic role or ADMIN.
     *
     * @param channelId channel identifier.
     * @param before cursor: only messages older than this timestamp. Null for the first page.
     * @param limit how many messages to return.
     * @return messages, newest first.
     */
    default List<ChatMessage> findRetainedHistoryPage(UUID channelId, Instant before, Limit limit) {
        if (before == null) {
            return findFirstRetainedHistoryPage(channelId, limit);
        }
        return findRetainedHistoryPageBefore(channelId, before, limit);
    }

    /**
     * Reads the newest page of a retained channel's history.
     *
     * @param channelId channel identifier.
     * @param limit how many messages to return.
     * @return newest messages first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                  )
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findFirstRetainedHistoryPage(@Param("channelId") UUID channelId,
                                                   Limit limit);

    /**
     * Reads the page of retained history older than a cursor.
     *
     * @param channelId channel identifier.
     * @param before only messages older than this timestamp.
     * @param limit how many messages to return.
     * @return messages older than the cursor, newest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                  )
              AND m.createdAt < :before
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findRetainedHistoryPageBefore(@Param("channelId") UUID channelId,
                                                    @Param("before") Instant before,
                                                    Limit limit);

    /**
     * People a message mentions (HU3/16), read where a live delivery only has the message at hand.
     *
     * @param messageId message identifier.
     * @return the people mentioned, empty when it mentions nobody.
     */
    @Query("""
            SELECT mm.mentionedUserId FROM ChatMessageMention mm
            WHERE mm.messageId = :messageId
            """)
    List<UUID> findMentionedUserIds(@Param("messageId") UUID messageId);

    /**
     * Reads the lines newer than a message, for the page around it (HU3/16).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param after only messages newer than this timestamp.
     * @param limit how many messages to return.
     * @return the messages right after the timestamp, oldest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
              AND m.createdAt > :after
            ORDER BY m.createdAt ASC
            """)
    List<ChatMessage> findHistoryPageAfter(@Param("channelId") UUID channelId,
                                           @Param("userId") UUID userId,
                                           @Param("after") Instant after,
                                           Limit limit);

    /**
     * Reads the lines of a retained channel newer than a message, for the page around it (HU3/16).
     *
     * @param channelId channel identifier.
     * @param after only messages newer than this timestamp.
     * @param limit how many messages to return.
     * @return the messages right after the timestamp, oldest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                  )
              AND m.createdAt > :after
            ORDER BY m.createdAt ASC
            """)
    List<ChatMessage> findRetainedHistoryPageAfter(@Param("channelId") UUID channelId,
                                                   @Param("after") Instant after,
                                                   Limit limit);

    /**
     * Reads the replies of a thread, oldest first, for a caller who must belong to the channel.
     *
     * @param parentMessageId message the thread hangs off.
     * @param userId caller identifier.
     * @return replies in the order they were written.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.parentMessageId = :parentMessageId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
            ORDER BY m.createdAt ASC
            """)
    List<ChatMessage> findThreadReplies(@Param("parentMessageId") UUID parentMessageId,
                                        @Param("userId") UUID userId);


    /**
     * Reads what was published in a channel after a cursor, for a caller who must be an active
     * member of it: what a client that was disconnected for a while did not get.
     *
     * <p>Oldest first, which is the order the client has to replay them in, and on the same
     * {@code (channel_id, created_at)} index the history page rides.</p>
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param after only messages newer than this timestamp.
     * @param limit how many messages to return.
     * @return messages newer than the cursor, oldest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
              AND m.createdAt > :after
            ORDER BY m.createdAt ASC
            """)
    List<ChatMessage> findMissedSince(@Param("channelId") UUID channelId,
                                      @Param("userId") UUID userId,
                                      @Param("after") Instant after,
                                      Limit limit);
    /**
     * Finds the message a client already sent under this identifier, so a retry does not create a
     * second one.
     *
     * @param channelId channel identifier.
     * @param authorId author identifier.
     * @param clientMessageId identifier the client generated.
     * @return the message already stored, if any.
     */
    Optional<ChatMessage> findByChannelIdAndAuthorIdAndClientMessageId(UUID channelId, UUID authorId,
                                                                       String clientMessageId);

    /**
     * Lists every message of a channel. For retention and purge, which work on the whole channel.
     *
     * @param channelId channel identifier.
     * @return messages of that channel.
     */
    List<ChatMessage> findByChannelId(UUID channelId);

    /**
     * Lists the messages of a channel that are not protected from purges.
     *
     * @param channelId channel identifier.
     * @return purgeable messages.
     */
    List<ChatMessage> findByChannelIdAndRetainedFalse(UUID channelId);

    /**
     * Lists the messages of a channel that are protected from purges.
     *
     * @param channelId channel identifier.
     * @return retained messages.
     */
    List<ChatMessage> findByChannelIdAndRetainedTrue(UUID channelId);

    /**
     * Lists messages that are still waiting for moderation after the retention window.
     *
     * @param status moderation status to find.
     * @param before cutoff timestamp.
     * @return messages older than the cutoff with that status.
     */
    List<ChatMessage> findByModerationStatusAndCreatedAtBefore(ModerationStatus status, Instant before);

    /**
     * Finds the message right before another one, for the adjacent context moderation sends to G03.
     *
     * @param channelId channel identifier.
     * @param createdAt timestamp to look back from.
     * @return the previous message, if any.
     */
    Optional<ChatMessage> findFirstByChannelIdAndCreatedAtLessThanOrderByCreatedAtDesc(
            UUID channelId, Instant createdAt);

    /**
     * Finds the message right after another one, for the adjacent context moderation sends to G03.
     *
     * @param channelId channel identifier.
     * @param createdAt timestamp to look forward from.
     * @return the next message, if any.
     */
    Optional<ChatMessage> findFirstByChannelIdAndCreatedAtGreaterThanOrderByCreatedAtAsc(
            UUID channelId, Instant createdAt);

    /**
     * Reads the visible messages of a channel that come before a reference instant, newest first: the
     * previous context of a message sent into the channel.
     *
     * <p>Blocked and pending messages are left out by the query rather than by the caller, because a
     * hidden message must not occupy one of the two positions the context keeps. Newest first, since
     * the limit has to cut the far end and the caller reverses what it gets.</p>
     *
     * @param channelId channel the message is sent to.
     * @param reference instant the message lands.
     * @param limit how many messages to return.
     * @return the newest visible messages before the reference, newest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND m.createdAt < :reference
              AND m.moderationStatus NOT IN (
                  com.utn.socialnotifications.chat.model.ModerationStatus.BLOCKED,
                  com.utn.socialnotifications.chat.model.ModerationStatus.PENDING)
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findContextBeforeInChannel(@Param("channelId") UUID channelId,
                                                 @Param("reference") Instant reference,
                                                 Limit limit);

    /**
     * Reads the visible message of a channel that comes right after a reference instant: what a
     * re-evaluated message has already behind it. Oldest first, because the limit keeps the nearest
     * one.
     *
     * @param channelId channel the message is sent to.
     * @param reference instant the message lands.
     * @param limit how many messages to return.
     * @return the visible messages after the reference, oldest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND m.createdAt > :reference
              AND m.moderationStatus NOT IN (
                  com.utn.socialnotifications.chat.model.ModerationStatus.BLOCKED,
                  com.utn.socialnotifications.chat.model.ModerationStatus.PENDING)
            ORDER BY m.createdAt ASC
            """)
    List<ChatMessage> findContextAfterInChannel(@Param("channelId") UUID channelId,
                                                @Param("reference") Instant reference,
                                                Limit limit);

    /**
     * Reads the visible messages of a thread that come before a reference instant, newest first.
     *
     * <p>The scope is the parent itself plus everything answering to it, so the parent counts as the
     * first element of its own thread. Written as an explicit disjunction rather than two queries
     * merged in Java, because the parent must be able to be the nearest previous message of its own
     * thread.</p>
     *
     * @param parentMessageId message the thread hangs off.
     * @param reference instant the message lands.
     * @param limit how many messages to return.
     * @return the newest visible messages of the thread before the reference, newest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE (m.id = :parentMessageId OR m.parentMessageId = :parentMessageId)
              AND m.createdAt < :reference
              AND m.moderationStatus NOT IN (
                  com.utn.socialnotifications.chat.model.ModerationStatus.BLOCKED,
                  com.utn.socialnotifications.chat.model.ModerationStatus.PENDING)
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findContextBeforeInThread(@Param("parentMessageId") UUID parentMessageId,
                                                @Param("reference") Instant reference,
                                                Limit limit);

    /**
     * Reads the visible message of a thread that comes right after a reference instant.
     *
     * @param parentMessageId message the thread hangs off.
     * @param reference instant the message lands.
     * @param limit how many messages to return.
     * @return the visible messages of the thread after the reference, oldest first.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE (m.id = :parentMessageId OR m.parentMessageId = :parentMessageId)
              AND m.createdAt > :reference
              AND m.moderationStatus NOT IN (
                  com.utn.socialnotifications.chat.model.ModerationStatus.BLOCKED,
                  com.utn.socialnotifications.chat.model.ModerationStatus.PENDING)
            ORDER BY m.createdAt ASC
            """)
    List<ChatMessage> findContextAfterInThread(@Param("parentMessageId") UUID parentMessageId,
                                               @Param("reference") Instant reference,
                                               Limit limit);

    /**
     * Lists id, parent and retention class of every message of a channel, without loading entities.
     * The course purge plans its deletes from this (HU 5/1 - T03).
     *
     * @param channelId channel identifier.
     * @return one reference per message of the channel.
     */
    @Query("""
            SELECT m.id AS id, m.parentMessageId AS parentMessageId, m.retentionClass AS retentionClass
            FROM ChatMessage m
            WHERE m.channelId = :channelId
            """)
    List<ChatMessagePurgeRef> findPurgeRefsByChannelId(@Param("channelId") UUID channelId);

    /**
     * Lists the messages of a channel that the course purge must keep on their own account (BR-01).
     *
     * <p>A message is kept when it is not {@code social}, is retained, is held by an incident, is still
     * waiting for moderation, or has any incident or moderation-expiry row. These are moderation records
     * the academic regime keeps, and their foreign keys have no cascade: deleting the message would fail.
     * Ancestors of a kept message are kept too, but that is worked out by the caller from
     * {@link #findPurgeRefsByChannelId(UUID)}.</p>
     *
     * @param channelId channel identifier.
     * @param social the retention class the purge removes.
     * @param pending the moderation status that keeps a message out of the purge.
     * @return ids of the messages that must stay.
     */
    @Query("""
            SELECT m.id FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (m.retentionClass <> :social
                   OR m.retained = true
                   OR m.retainedByIncident = true
                   OR m.moderationStatus = :pending
                   OR EXISTS (SELECT 1 FROM ChatModerationIncident i WHERE i.messageId = m.id)
                   OR EXISTS (SELECT 1 FROM ChatModerationExpiry e WHERE e.messageId = m.id)
                   OR EXISTS (SELECT 1 FROM ChatIncidentMessage cim
                              WHERE cim.messageId = m.id
                                AND cim.incident.status = com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus.ABIERTO))
            """)
    List<UUID> findPurgeProtectedIdsByChannelId(@Param("channelId") UUID channelId,
                                                @Param("social") RetentionClass social,
                                                @Param("pending") ModerationStatus pending);

    /**
     * Lists the messages of a channel that the course purge must keep, for the {@code SOCIAL} purge.
     *
     * @param channelId channel identifier.
     * @return ids of the messages that must stay.
     */
    default List<UUID> findPurgeProtectedIdsByChannelId(UUID channelId) {
        return findPurgeProtectedIdsByChannelId(channelId, RetentionClass.SOCIAL, ModerationStatus.PENDING);
    }

    /**
     * Bulk deletes messages by their identifiers without loading entities into the persistence context.
     * Messages protected by retention or open incidents are guarded and skipped (BR-01, BR-02).
     *
     * @param ids collection of message identifiers.
     * @return number of messages deleted.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM ChatMessage m
            WHERE m.id IN :ids
              AND m.retained = false
              AND m.retainedByIncident = false
            """)
    int deleteByIdInBatch(@Param("ids") Collection<UUID> ids);

    /**
     * Lists which of the given message identifiers currently exist in the database.
     *
     * @param ids message identifiers to check.
     * @return identifiers of messages currently stored.
     */
    @Query("SELECT m.id FROM ChatMessage m WHERE m.id IN :ids")
    List<UUID> findExistingIds(@Param("ids") Collection<UUID> ids);

    /**
     * Protects all messages in a channel under academic retention (HU 5/2 - T03).
     *
     * @param channelId channel identifier.
     * @return count of updated messages.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ChatMessage m SET m.retained = true WHERE m.channelId = :channelId")
    int markChannelMessagesRetained(@Param("channelId") UUID channelId);

    /**
     * Updates the incident retention flag for a collection of message identifiers.
     *
     * @param ids collection of message identifiers.
     * @param retained true to mark as retained by incident, false to clear.
     * @return count of updated messages.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ChatMessage m SET m.retainedByIncident = :retained WHERE m.id IN :ids")
    int updateRetainedByIncident(@Param("ids") Collection<UUID> ids, @Param("retained") boolean retained);

    /**
     * Protects and assigns retention expiration to AI messages in a channel (HU 5/4 - T02, RF-CHT-08, RF-IA-02).
     *
     * @param channelId channel identifier.
     * @param expiresAt retention expiration timestamp calculated from PAR-16.
     * @return count of updated AI messages.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE ChatMessage m
            SET m.retained = true, m.retentionUntil = :expiresAt
            WHERE m.channelId = :channelId
              AND m.retentionClass = com.utn.socialnotifications.chat.model.RetentionClass.AI
              AND m.retentionUntil IS NULL
            """)
    int assignAiRetentionUntil(@Param("channelId") UUID channelId, @Param("expiresAt") Instant expiresAt);

    /**
     * Reads a page of history for a channel excluding AI retention interactions (HU 5/4 - T02).
     * Used when a student queries the history of an archived channel.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param before cursor: only messages older than this timestamp, or null for newest page.
     * @param limit maximum messages.
     * @return messages older than the cursor without AI interactions.
     */
    default List<ChatMessage> findHistoryPageWithoutAi(UUID channelId, UUID userId, Instant before, Limit limit) {
        if (before == null) {
            return findFirstHistoryPageWithoutAi(channelId, userId, limit);
        }
        return findHistoryPageBeforeWithoutAi(channelId, userId, before, limit);
    }

    /**
     * Reads the newest page of history excluding AI retention interactions (HU 5/4 - T02).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param limit maximum messages.
     * @return newest messages first without AI interactions.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND m.retentionClass <> com.utn.socialnotifications.chat.model.RetentionClass.AI
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findFirstHistoryPageWithoutAi(@Param("channelId") UUID channelId,
                                                    @Param("userId") UUID userId,
                                                    Limit limit);

    /**
     * Reads the page of history older than a cursor excluding AI retention interactions (HU 5/4 - T02).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param before cursor timestamp.
     * @param limit maximum messages.
     * @return messages older than the cursor without AI interactions.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.channelId = :channelId
              AND (
                    m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED
                    OR m.publishedAt IS NOT NULL
                    OR (m.moderationStatus = com.utn.socialnotifications.chat.model.ModerationStatus.PENDING
                        AND m.authorId = :userId)
                  )
              AND m.retentionClass <> com.utn.socialnotifications.chat.model.RetentionClass.AI
              AND EXISTS (SELECT 1 FROM ChatChannelMember cm
                          WHERE cm.channelId = m.channelId AND cm.userId = :userId
                            AND cm.leftAt IS NULL)
              AND m.createdAt < :before
            ORDER BY m.createdAt DESC
            """)
    List<ChatMessage> findHistoryPageBeforeWithoutAi(@Param("channelId") UUID channelId,
                                                     @Param("userId") UUID userId,
                                                     @Param("before") Instant before,
                                                     Limit limit);

    /**
     * Finds AI messages whose retention period has expired (HU 5/4 - T02, HU 5/5).
     *
     * @param now current cutoff instant.
     * @param pageable page limit.
     * @return expired AI messages.
     */
    @Query("""
            SELECT m FROM ChatMessage m
            WHERE m.retentionClass = com.utn.socialnotifications.chat.model.RetentionClass.AI
              AND m.retentionUntil IS NOT NULL
              AND m.retentionUntil <= :now
            ORDER BY m.retentionUntil ASC
            """)
    List<ChatMessage> findExpiredAiMessages(@Param("now") Instant now, Pageable pageable);

    /**
     * Claims AI messages due for expiration locking them against other replicas (HU 5/4 - T02, HU 5/5).
     *
     * @param now current cutoff instant.
     * @param batch maximum batch size.
     * @return locked AI messages due for expiration.
     */
    @Query(value = """
            SELECT * FROM chat_message
            WHERE retention_class = 'AI'
              AND retention_until IS NOT NULL
              AND retention_until <= :now
            ORDER BY retention_until ASC
            LIMIT :batch
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<ChatMessage> claimExpiredAiMessages(@Param("now") Instant now, @Param("batch") int batch);

    /**
     * Lists identifiers among the given ones that have retention_class = AI (HU 5/4 - T03, BR-01).
     * Used by the social purge guard to abort if an AI message was erroneously included in a purge batch.
     *
     * @param ids candidate message identifiers.
     * @return identifiers that belong to AI retention class.
     */
    @Query("""
            SELECT m.id FROM ChatMessage m
            WHERE m.id IN :ids
              AND m.retentionClass = com.utn.socialnotifications.chat.model.RetentionClass.AI
            """)
    List<UUID> findAiMessageIdsInBatch(@Param("ids") Collection<UUID> ids);

    /**
     * Counts academic messages retained for a given course (HU 5/5 - T01, BR-03).
     *
     * @param courseId course identifier.
     * @return count of academic messages.
     */
    @Query("""
            SELECT COUNT(m) FROM ChatMessage m
            WHERE (m.retentionClass = com.utn.socialnotifications.chat.model.RetentionClass.ACADEMIC OR m.retentionClass IS NULL)
              AND (
                  m.channelId IN (SELECT c.id FROM ChatChannel c WHERE c.courseId = :courseId)
                  OR m.channelId IN (SELECT r.channelId FROM ChannelRetention r WHERE r.courseId = :courseId)
              )
            """)
    long countAcademicMessagesByCourseId(@Param("courseId") UUID courseId);

    /**
     * Counts AI interaction messages retained for a given course (HU 5/5 - T01, BR-03).
     *
     * @param courseId course identifier.
     * @return count of AI messages.
     */
    @Query("""
            SELECT COUNT(m) FROM ChatMessage m
            WHERE m.retentionClass = com.utn.socialnotifications.chat.model.RetentionClass.AI
              AND (
                  m.channelId IN (SELECT c.id FROM ChatChannel c WHERE c.courseId = :courseId)
                  OR m.channelId IN (SELECT r.channelId FROM ChannelRetention r WHERE r.courseId = :courseId)
              )
            """)
    long countAiMessagesByCourseId(@Param("courseId") UUID courseId);

    /**
     * Updates retention_until timestamp for all AI interaction messages in a course (HU 5/5 - T02).
     *
     * @param courseId course identifier.
     * @param newUntil new expiration timestamp.
     * @return count of updated message rows.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE ChatMessage m
            SET m.retentionUntil = :newUntil
            WHERE m.retentionClass = com.utn.socialnotifications.chat.model.RetentionClass.AI
              AND (
                  m.channelId IN (SELECT c.id FROM ChatChannel c WHERE c.courseId = :courseId)
                  OR m.channelId IN (SELECT r.channelId FROM ChannelRetention r WHERE r.courseId = :courseId)
              )
            """)
    int updateAiMessagesRetentionUntilByCourseId(@Param("courseId") UUID courseId, @Param("newUntil") Instant newUntil);
}

