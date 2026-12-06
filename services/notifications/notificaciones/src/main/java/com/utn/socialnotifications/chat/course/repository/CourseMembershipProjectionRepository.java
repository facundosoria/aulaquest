package com.utn.socialnotifications.chat.course.repository;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjectionId;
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
 * Local memberships and roles of every course.
 *
 * <p>History is kept, so most queries ask for the active link explicitly: a row whose
 * {@code active} is false is the record of somebody who left, not a membership.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface CourseMembershipProjectionRepository
        extends JpaRepository<CourseMembershipProjection, CourseMembershipProjectionId> {

    /**
     * Lists the active members of a course.
     *
     * @param courseId course (cohort) identifier.
     * @return active memberships of that course.
     */
    List<CourseMembershipProjection> findByCourseIdAndActiveTrue(UUID courseId);

    /**
     * Lists the courses a person is currently active in.
     *
     * @param userId user identifier.
     * @return active memberships of that person.
     */
    List<CourseMembershipProjection> findByUserIdAndActiveTrue(UUID userId);

    /**
     * Finds the link between a person and a course, active or not.
     *
     * @param courseId course (cohort) identifier.
     * @param userId user identifier.
     * @return the membership, if the pair was ever projected.
     */
    Optional<CourseMembershipProjection> findByCourseIdAndUserId(UUID courseId, UUID userId);

    /**
     * Finds the courses, among a set, where a person is currently active. Used to intersect two
     * people's active courses without loading their whole history.
     *
     * @param courseIds candidate courses.
     * @param userId user identifier.
     * @return the person's active memberships in those courses.
     */
    List<CourseMembershipProjection> findByCourseIdInAndUserIdAndActiveTrue(Collection<UUID> courseIds,
                                                                            UUID userId);

    /**
     * Lists a person's links with a role, active or not, to keep a historical teacher-student link.
     *
     * @param userId user identifier.
     * @param role role in the course.
     * @return the person's memberships with that role.
     */
    List<CourseMembershipProjection> findByUserIdAndRole(UUID userId, ParticipantRole role);

    /**
     * Finds the members with a role in a set of courses, active or not, to list a teacher's students.
     *
     * @param courseIds candidate courses.
     * @param role role to match.
     * @return matching memberships.
     */
    List<CourseMembershipProjection> findByCourseIdInAndRole(Collection<UUID> courseIds, ParticipantRole role);

    /**
     * Finds one page of members with a role in a set of courses, active or not, to list a teacher's students.
     *
     * @param courseIds candidate courses.
     * @param role role to match.
     * @param pageable pagination and sorting parameters.
     * @return page of matching memberships.
     */
    Page<CourseMembershipProjection> findByCourseIdInAndRole(Collection<UUID> courseIds,
                                                             ParticipantRole role,
                                                             Pageable pageable);

    /**
     * Which of these people share an active course with somebody, in one query.
     *
     * <p>It answers whether two people share a course, which the global directory reports as
     * {@code shares_course}. It covers every role, not only students: a teacher and their student
     * share the course the same way two classmates do. The course itself has to be active, so an
     * archived cohort stops counting.</p>
     *
     * @param actor person asking.
     * @param candidates people to filter.
     * @return the candidates who share an active course with the actor.
     */
    @Query("""
            SELECT DISTINCT peer.userId
            FROM CourseMembershipProjection mine, CourseMembershipProjection peer, CourseProjection course
            WHERE mine.userId = :actor
              AND mine.active = true
              AND peer.courseId = mine.courseId
              AND peer.active = true
              AND peer.userId IN :candidates
              AND course.courseId = mine.courseId
              AND course.status = com.utn.socialnotifications.chat.course.model.CourseStatus.ACTIVE
            """)
    List<UUID> findVisiblePeerIds(@Param("actor") UUID actor, @Param("candidates") Collection<UUID> candidates);

    /**
     * Active courses the actor shares with each of these people, with the visible names.
     *
     * @param actor person asking.
     * @param peers people to compare.
     * @return one row per shared active course.
     */
    @Query("""
            SELECT peer.userId AS peerId,
                   course.courseId AS courseId,
                   course.displayName AS displayName,
                   course.cohortName AS cohortName
            FROM CourseMembershipProjection mine, CourseMembershipProjection peer, CourseProjection course
            WHERE mine.userId = :actor
              AND mine.active = true
              AND peer.courseId = mine.courseId
              AND peer.active = true
              AND peer.userId IN :peers
              AND course.courseId = mine.courseId
              AND course.status = com.utn.socialnotifications.chat.course.model.CourseStatus.ACTIVE
            ORDER BY course.displayName, course.cohortName
            """)
    List<SharedCourseView> findSharedActiveCourses(@Param("actor") UUID actor,
                                                   @Param("peers") Collection<UUID> peers);
}
