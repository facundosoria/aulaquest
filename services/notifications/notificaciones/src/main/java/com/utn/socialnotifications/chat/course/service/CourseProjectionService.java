package com.utn.socialnotifications.chat.course.service;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Internal read API over the local course projection (HU3/12, T06).
 *
 * <p>Answers the permission questions the rest of the chat module asks, without ever calling the
 * courses microservice. Unknown courses and unknown links resolve to "not allowed", never to an
 * error, because a missing projection row must never widen a permission.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseProjectionService {

    /** Course states. */
    private final CourseProjectionRepository courseRepository;

    /** Memberships and roles. */
    private final CourseMembershipProjectionRepository membershipRepository;

    /** Cached per-user active courses, which backs the eligibility question. */
    private final CourseEligibilityService eligibility;

    /**
     * Creates the service.
     *
     * @param courses course projection repository.
     * @param memberships membership projection repository.
     * @param eligibilityService cached eligibility query.
     */
    public CourseProjectionService(final CourseProjectionRepository courses,
                                   final CourseMembershipProjectionRepository memberships,
                                   final CourseEligibilityService eligibilityService) {
        this.courseRepository = courses;
        this.membershipRepository = memberships;
        this.eligibility = eligibilityService;
    }

    /**
     * Returns the full projection row of a course.
     *
     * @param courseId course identifier.
     * @return projection entity if found.
     */
    @Transactional(readOnly = true)
    public Optional<CourseProjection> course(final UUID courseId) {
        return courseRepository.findById(courseId);
    }

    /**
     * Returns the state of a course.
     *
     * @param courseId course (cohort) identifier.
     * @return its normalized state, or {@link CourseStatus#DISABLED} when it is not projected.
     */
    @Transactional(readOnly = true)
    public CourseStatus courseStatus(final UUID courseId) {
        return courseRepository.findById(courseId)
                .map(CourseProjection::getStatus)
                .orElse(CourseStatus.DISABLED);
    }

    /**
     * Finds the organization that owns a course, when the course has been projected.
     *
     * @param courseId course (cohort) identifier.
     * @return the owning organization, or empty when the course is unknown.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> ownerOf(final UUID courseId) {
        return courseRepository.findById(courseId).map(CourseProjection::getOrganizationId);
    }

    /**
     * Reads the organization that owns a projected course.
     *
     * @param courseId course (cohort) identifier.
     * @return the owning organization.
     * @throws java.util.NoSuchElementException when the course was never projected.
     */
    @Transactional(readOnly = true)
    public UUID organizationId(final UUID courseId) {
        return courseRepository.findById(courseId).orElseThrow().getOrganizationId();
    }

    /**
     * Returns the active courses two people share, the eligibility question of the direct chats.
     *
     * @param firstUserId one person.
     * @param secondUserId the other person.
     * @return the shared active course identifiers, empty when there is none.
     */
    @Transactional(readOnly = true)
    public List<UUID> commonActiveCourses(final UUID firstUserId, final UUID secondUserId) {
        final Set<UUID> firstCourses = new HashSet<>(eligibility.activeCoursesOf(firstUserId));
        if (firstCourses.isEmpty()) {
            return List.of();
        }
        final List<UUID> shared = new ArrayList<>();
        for (final UUID courseId : eligibility.activeCoursesOf(secondUserId)) {
            if (firstCourses.contains(courseId)) {
                shared.add(courseId);
            }
        }
        return shared;
    }

    /**
     * Returns the courses that link a teacher to a student, including ones that already ended.
     *
     * @param teacherId teacher identifier.
     * @param studentId student identifier.
     * @return the shared courses, empty when there is none.
     */
    @Transactional(readOnly = true)
    public List<UUID> teacherStudentCourses(final UUID teacherId, final UUID studentId) {
        final Set<UUID> teacherCourses = courseIdsWithRole(teacherId, ParticipantRole.PROFESSOR);
        final Set<UUID> studentCourses = courseIdsWithRole(studentId, ParticipantRole.STUDENT);
        teacherCourses.retainAll(studentCourses);
        return List.copyOf(teacherCourses);
    }

    /**
     * Lists the courses/cohorts taught by a teacher.
     *
     * @param teacherId teacher identifier.
     * @return course projections for that teacher.
     */
    @Transactional(readOnly = true)
    public List<CourseProjection> coursesOfTeacher(final UUID teacherId) {
        final Set<UUID> courseIds = courseIdsWithRole(teacherId, ParticipantRole.PROFESSOR);
        if (courseIds.isEmpty()) {
            return List.of();
        }
        return courseRepository.findAllById(courseIds);
    }

    /**
     * Lists the students of every course a teacher taught, active or historical (HU3/4, T06).
     *
     * @param teacherId teacher identifier.
     * @return the student memberships across the teacher's courses.
     */
    @Transactional(readOnly = true)
    public List<CourseMembershipProjection> studentsOfTeacher(final UUID teacherId) {
        return studentsOfTeacher(teacherId, null, null);
    }

    /**
     * Lists the students taught by a teacher, optionally filtered by parent course or specific cohort.
     *
     * @param teacherId teacher identifier.
     * @param parentCourseId parent course/subject filter, null for all.
     * @param cohortId specific cohort/commission filter, null for all.
     * @return student memberships matching the criteria.
     */
    @Transactional(readOnly = true)
    public List<CourseMembershipProjection> studentsOfTeacher(final UUID teacherId,
                                                              final UUID parentCourseId,
                                                              final UUID cohortId) {
        final Set<UUID> targetCourses = resolveTargetCourses(teacherId, parentCourseId, cohortId);
        if (targetCourses.isEmpty()) {
            return List.of();
        }
        return membershipRepository.findByCourseIdInAndRole(targetCourses, ParticipantRole.STUDENT);
    }

    /**
     * Lists one page of students taught by a teacher, optionally filtered by parent course or cohort.
     *
     * @param teacherId teacher identifier.
     * @param parentCourseId parent course/subject filter, null for all.
     * @param cohortId specific cohort/commission filter, null for all.
     * @param pageable pagination and sorting parameters.
     * @return page of student memberships matching the criteria.
     */
    @Transactional(readOnly = true)
    public Page<CourseMembershipProjection> studentsOfTeacher(final UUID teacherId,
                                                              final UUID parentCourseId,
                                                              final UUID cohortId,
                                                              final Pageable pageable) {
        final Set<UUID> targetCourses = resolveTargetCourses(teacherId, parentCourseId, cohortId);
        if (targetCourses.isEmpty()) {
            return Page.empty(pageable);
        }
        return membershipRepository.findByCourseIdInAndRole(targetCourses, ParticipantRole.STUDENT, pageable);
    }

    /**
     * Lists the current members of a course, with their role.
     *
     * @param courseId course (cohort) identifier.
     * @return active memberships of that course.
     */
    @Transactional(readOnly = true)
    public List<CourseMembershipProjection> activeMembers(final UUID courseId) {
        return membershipRepository.findByCourseIdAndActiveTrue(courseId);
    }

    /**
     * Resolves the course identifiers taught by a teacher matching the optional parent course or cohort filter.
     *
     * @param teacherId teacher identifier.
     * @param parentCourseId optional parent course filter.
     * @param cohortId optional cohort filter.
     * @return matching course identifiers.
     */
    private Set<UUID> resolveTargetCourses(final UUID teacherId,
                                           final UUID parentCourseId,
                                           final UUID cohortId) {
        final Set<UUID> teacherCourseIds = courseIdsWithRole(teacherId, ParticipantRole.PROFESSOR);
        if (teacherCourseIds.isEmpty()) {
            return Set.of();
        }
        if (cohortId != null) {
            return teacherCourseIds.contains(cohortId) ? Set.of(cohortId) : Set.of();
        }
        if (parentCourseId != null) {
            final List<CourseProjection> cohorts = courseRepository.findByParentCourseId(parentCourseId);
            final Set<UUID> matching = new HashSet<>();
            for (final CourseProjection c : cohorts) {
                if (teacherCourseIds.contains(c.getCourseId())) {
                    matching.add(c.getCourseId());
                }
            }
            if (teacherCourseIds.contains(parentCourseId)) {
                matching.add(parentCourseId);
            }
            return matching;
        }
        return teacherCourseIds;
    }

    /**
     * Lists the courses a person is linked to with a role, active or historical.
     *
     * @param userId user identifier.
     * @param role role in the course.
     * @return course identifiers.
     */
    private Set<UUID> courseIdsWithRole(final UUID userId, final ParticipantRole role) {
        final Set<UUID> courseIds = new HashSet<>();
        for (final CourseMembershipProjection membership : membershipRepository.findByUserIdAndRole(userId, role)) {
            courseIds.add(membership.getCourseId());
        }
        return courseIds;
    }
}
