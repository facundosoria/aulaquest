package com.utn.socialnotifications.chat.course;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProcessedEvent;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProcessedEventRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persistence tests of the course projection (HU3/12, T03 and T06): the entities map to their
 * tables and the derived queries used to resolve permissions return what they must.
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/12 / T03 — Course projection persistence")
class CourseProjectionRepositoryTest {

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private CourseProcessedEventRepository processedEventRepository;

    @Test
    @DisplayName("A course state is stored and read back")
    void courseStateIsStoredAndReadBack() {
        UUID courseId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, now));

        CourseProjection stored = courseRepository.findById(courseId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CourseStatus.ACTIVE);
        assertThat(stored.getUpdatedAt()).isEqualTo(now);
        assertThat(courseRepository.findByStatus(CourseStatus.ACTIVE)).contains(stored);
    }

    @Test
    @DisplayName("Memberships are listed by course and by user")
    void membershipsAreListedByCourseAndByUser() {
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        membershipRepository.saveAndFlush(
                new CourseMembershipProjection(courseId, studentId, ParticipantRole.STUDENT, now));
        membershipRepository.saveAndFlush(
                new CourseMembershipProjection(courseId, professorId, ParticipantRole.PROFESSOR, now));

        assertThat(membershipRepository.findByCourseIdAndActiveTrue(courseId))
                .extracting(CourseMembershipProjection::getUserId)
                .containsExactlyInAnyOrder(studentId, professorId);
        assertThat(membershipRepository.findByUserIdAndActiveTrue(studentId))
                .extracting(CourseMembershipProjection::getCourseId)
                .containsExactly(courseId);
        assertThat(membershipRepository.findByCourseIdAndUserId(courseId, studentId))
                .get()
                .extracting(CourseMembershipProjection::getRole)
                .isEqualTo(ParticipantRole.STUDENT);
    }

    @Test
    @DisplayName("Deactivation keeps the row but drops it from the active queries")
    void deactivationKeepsTheRowButDropsItFromTheActiveQueries() {
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant joinedAt = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MILLIS);
        Instant leftAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        CourseMembershipProjection membership =
                new CourseMembershipProjection(courseId, studentId, ParticipantRole.STUDENT, joinedAt);
        membershipRepository.saveAndFlush(membership);

        membership.deactivate(leftAt);
        membershipRepository.saveAndFlush(membership);

        assertThat(membershipRepository.findByCourseIdAndActiveTrue(courseId)).isEmpty();
        assertThat(membershipRepository.findByUserIdAndActiveTrue(studentId)).isEmpty();
        assertThat(membershipRepository.findByCourseIdAndUserId(courseId, studentId))
                .get()
                .extracting(CourseMembershipProjection::isActive)
                .isEqualTo(false);
    }

    @Test
    @DisplayName("A processed event is recognized by its identifier")
    void processedEventsAreRecognized() {
        UUID eventId = UUID.randomUUID();
        processedEventRepository.saveAndFlush(new CourseProcessedEvent(eventId, Instant.now()));

        assertThat(processedEventRepository.existsByEventId(eventId)).isTrue();
        assertThat(processedEventRepository.existsByEventId(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("Courses can be listed by parent course identifier")
    void coursesAreListedByParentCourseId() {
        final UUID parentId = UUID.randomUUID();
        final UUID cohort1 = UUID.randomUUID();
        final UUID cohort2 = UUID.randomUUID();
        final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        courseRepository.saveAndFlush(new CourseProjection(cohort1, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ACTIVE, now, parentId, "Grupo 1"));
        courseRepository.saveAndFlush(new CourseProjection(cohort2, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ACTIVE, now, parentId, "Grupo 2"));

        final java.util.List<CourseProjection> cohorts = courseRepository.findByParentCourseId(parentId);
        assertThat(cohorts).hasSize(2)
                .extracting(CourseProjection::getCohortName)
                .containsExactlyInAnyOrder("Grupo 1", "Grupo 2");
    }
}