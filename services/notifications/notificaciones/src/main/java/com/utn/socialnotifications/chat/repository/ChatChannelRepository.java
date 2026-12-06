package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Channels.
 *
 * <p>The methods that answer "which channel is this" for a request take the caller's id as well:
 * resolving a channel by id alone would let anybody read a conversation they do not belong to, so
 * membership is part of the query rather than a check somebody has to remember to write.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChatChannelRepository extends JpaRepository<ChatChannel, UUID> {

    /**
     * Finds the channel a pair or group key already opened, which is what makes opening idempotent.
     *
     * @param pairKey stable pair or group key.
     * @return the channel, if it exists.
     */
    Optional<ChatChannel> findByPairKey(String pairKey);

    /**
     * Locks one channel while opening unread windows for it.
     *
     * @param channelId channel identifier.
     * @return locked channel, if it exists.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ChatChannel c WHERE c.id = :channelId")
    Optional<ChatChannel> findByIdForUpdate(@Param("channelId") UUID channelId);

    /**
     * Finds every channel of a course, whatever its state.
     *
     * @param courseId course identifier.
     * @return channels of that course.
     */
    List<ChatChannel> findByCourseId(UUID courseId);

    /**
     * Finds the channels of a course in one state, for a phase change that only touches some.
     *
     * @param courseId course identifier.
     * @param status channel status.
     * @return matching channels.
     */
    List<ChatChannel> findByCourseIdAndStatus(UUID courseId, ChannelStatus status);

    /**
     * Resolves a channel for a caller who must be an active member of it.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @return the channel, or empty when the caller is not an active member.
     */
    @Query("""
            SELECT c FROM ChatChannel c
            WHERE c.id = :channelId
              AND EXISTS (SELECT 1 FROM ChatChannelMember m
                          WHERE m.channelId = c.id AND m.userId = :userId AND m.leftAt IS NULL)
            """)
    Optional<ChatChannel> findForMember(@Param("channelId") UUID channelId,
                                        @Param("userId") UUID userId);

    /**
     * Lists the channels a person currently belongs to.
     *
     * @param userId caller identifier.
     * @return channels with an active membership for that person.
     */
    @Query("""
            SELECT c FROM ChatChannel c
            WHERE EXISTS (SELECT 1 FROM ChatChannelMember m
                          WHERE m.channelId = c.id AND m.userId = :userId AND m.leftAt IS NULL)
            ORDER BY c.createdAt DESC
            """)
    List<ChatChannel> findAllForMember(@Param("userId") UUID userId);

    /**
     * Lists the visible channels a person currently belongs to in pages.
     *
     * <p>A draft course channel is visible only to its professors, and archived channels
     * are not listed to anyone.</p>
     *
     * @param userId caller identifier.
     * @param pageable pagination parameters.
     * @return page of channels visible to the caller.
     */
    @Query(value = """
            SELECT c FROM ChatChannel c
            WHERE EXISTS (SELECT 1 FROM ChatChannelMember m
                          WHERE m.channelId = c.id
                            AND m.userId = :userId
                            AND m.leftAt IS NULL
                            AND (c.status != com.utn.socialnotifications.chat.model.ChannelStatus.DRAFT
                                 OR m.memberRole = com.utn.socialnotifications.chat.conversation.ParticipantRole.PROFESSOR))
              AND c.archivedAt IS NULL
            ORDER BY c.createdAt DESC
            """,
            countQuery = """
            SELECT count(c) FROM ChatChannel c
            WHERE EXISTS (SELECT 1 FROM ChatChannelMember m
                          WHERE m.channelId = c.id
                            AND m.userId = :userId
                            AND m.leftAt IS NULL
                            AND (c.status != com.utn.socialnotifications.chat.model.ChannelStatus.DRAFT
                                 OR m.memberRole = com.utn.socialnotifications.chat.conversation.ParticipantRole.PROFESSOR))
              AND c.archivedAt IS NULL
            """)
    Page<ChatChannel> findVisibleForMember(@Param("userId") UUID userId, Pageable pageable);

    /**
     * Finds, among the given pair keys, the rooms a person currently belongs to.
     *
     * @param userId person whose membership is required.
     * @param pairKeys pair keys to look for.
     * @return the matching channels with an active membership for that person.
     */
    @Query("""
            SELECT c FROM ChatChannel c
            WHERE c.pairKey IN :pairKeys
              AND EXISTS (SELECT 1 FROM ChatChannelMember m
                          WHERE m.channelId = c.id AND m.userId = :userId AND m.leftAt IS NULL)
            """)
    List<ChatChannel> findDirectsOfMember(@Param("userId") UUID userId,
                                          @Param("pairKeys") Collection<String> pairKeys);
}
