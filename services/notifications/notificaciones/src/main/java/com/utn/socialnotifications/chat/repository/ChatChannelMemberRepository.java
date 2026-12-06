package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.ChatChannelMember;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Channel memberships, past and present.
 *
 * <p>Every query here filters on an open {@code leftAt}: a row with a leave date is history, and
 * treating it as a membership would let somebody who was removed from a course keep reading.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChatChannelMemberRepository extends JpaRepository<ChatChannelMember, UUID> {

    /**
     * Lists the active memberships of a person.
     *
     * @param userId user identifier.
     * @return active memberships.
     */
    List<ChatChannelMember> findByUserIdAndLeftAtIsNull(UUID userId);

    /**
     * Lists who currently belongs to a channel.
     *
     * @param channelId channel identifier.
     * @return active memberships of that channel.
     */
    List<ChatChannelMember> findByChannelIdAndLeftAtIsNull(UUID channelId);

    /**
     * Lists who currently belongs to each of several channels, in a single query.
     *
     * <p>It exists so a list of rooms does not ask for the roster of each one separately.</p>
     *
     * @param channelIds channel identifiers.
     * @return active memberships of those channels, in no particular order.
     */
    List<ChatChannelMember> findByChannelIdInAndLeftAtIsNull(Collection<UUID> channelIds);

    /**
     * Lists one page of the people who currently belong to a channel.
     *
     * @param channelId channel identifier.
     * @param pageable page request.
     * @return one page of active memberships.
     */
    Page<ChatChannelMember> findByChannelIdAndLeftAtIsNull(UUID channelId, Pageable pageable);

    /**
     * Answers whether a person currently belongs to a channel.
     *
     * @param channelId channel identifier.
     * @param userId user identifier.
     * @return true when there is an active membership.
     */
    boolean existsByChannelIdAndUserIdAndLeftAtIsNull(UUID channelId, UUID userId);

    /**
     * Finds the active membership of a person in a channel, to close it or read its role.
     *
     * @param channelId channel identifier.
     * @param userId user identifier.
     * @return the active membership, if any.
     */
    Optional<ChatChannelMember> findByChannelIdAndUserIdAndLeftAtIsNull(UUID channelId, UUID userId);

    /**
     * Answers whether a person is an active professor in any channel of a course (RF-USR-08, BR-01).
     *
     * @param userId user identifier.
     * @param courseId course identifier.
     * @return true when the person is an active professor in the course.
     */
    @Query("""
            SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END
            FROM ChatChannelMember m, ChatChannel c
            WHERE m.channelId = c.id
              AND c.courseId = :courseId
              AND m.userId = :userId
              AND m.memberRole = com.utn.socialnotifications.chat.conversation.ParticipantRole.PROFESSOR
              AND m.leftAt IS NULL
            """)
    boolean isTeacherOfCourse(@Param("userId") UUID userId, @Param("courseId") UUID courseId);

    /**
     * Lists the people who currently teach a course, one id each.
     *
     * @param courseId course identifier.
     * @return active professor ids of that course.
     */
    @Query("""
            SELECT DISTINCT m.userId
            FROM ChatChannelMember m, ChatChannel c
            WHERE m.channelId = c.id
              AND c.courseId = :courseId
              AND m.memberRole = com.utn.socialnotifications.chat.conversation.ParticipantRole.PROFESSOR
              AND m.leftAt IS NULL
            """)
    List<UUID> findActiveProfessorIdsByCourseId(@Param("courseId") UUID courseId);

    /**
     * Lists the course identifiers where the person is currently an active professor.
     *
     * @param userId user identifier.
     * @return active course identifiers taught by the user.
     */
    @Query("""
            SELECT DISTINCT c.courseId
            FROM ChatChannelMember m, ChatChannel c
            WHERE m.channelId = c.id
              AND c.courseId IS NOT NULL
              AND m.userId = :userId
              AND m.memberRole = com.utn.socialnotifications.chat.conversation.ParticipantRole.PROFESSOR
              AND m.leftAt IS NULL
            """)
    List<UUID> findCourseIdsByTeacherId(@Param("userId") UUID userId);

    /**
     * Lists the channels whose unread messages a person can still clear: they are an active member
     * and the channel was not archived. The unread badge counts only these, so a course the person
     * left or that ended never leaves a number they cannot make go away.
     *
     * @param userId user identifier.
     * @return channel identifiers.
     */
    @Query("""
            SELECT m.channelId
            FROM ChatChannelMember m, ChatChannel c
            WHERE m.channelId = c.id
              AND m.userId = :userId
              AND m.leftAt IS NULL
              AND c.archivedAt IS NULL
            """)
    List<UUID> findReadableChannelIds(@Param("userId") UUID userId);
}
