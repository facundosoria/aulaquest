package com.utn.socialnotifications.chat.course.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of the projection (HU3/12, T06): status, shared active courses and the historical
 * teacher-student link, all resolved locally and failing closed.
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/12 / T06 — Course projection queries")
class CourseProjectionServiceTest {

    @Autowired
    private CourseProjectionService service;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Test
    @DisplayName("An unknown course reads back as DISABLED, never as active")
    void unknownCourseIsDisabled() {
        assertThat(service.courseStatus(UUID.randomUUID())).isEqualTo(CourseStatus.DISABLED);
    }

    @Test
    @DisplayName("Two students share an active course")
    void twoStudentsShareAnActiveCourse() {
        UUID courseId = activeCourse();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        enroll(courseId, first);
        enroll(courseId, second);

        assertThat(service.commonActiveCourses(first, second)).containsExactly(courseId);
    }

    @Test
    @DisplayName("A course that is not active does not make two students eligible")
    void anInactiveCourseDoesNotMakeEligible() {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ARCHIVED, Instant.now()));
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        enroll(courseId, first);
        enroll(courseId, second);

        assertThat(service.commonActiveCourses(first, second)).isEmpty();
    }

    @Test
    @DisplayName("The teacher-student link survives the course ending")
    void theTeacherStudentLinkSurvivesTheCourseEnding() {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ARCHIVED, Instant.now()));
        UUID teacherId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        membershipRepository.saveAndFlush(new CourseMembershipProjection(courseId, teacherId,
                ParticipantRole.PROFESSOR, Instant.now()));
        enroll(courseId, studentId);

        assertThat(service.teacherStudentCourses(teacherId, studentId)).containsExactly(courseId);
    }

    @Test
    @DisplayName("Unrelated people have no link")
    void unrelatedPeopleHaveNoLink() {
        assertThat(service.teacherStudentCourses(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("The active members of a course are listed")
    void activeMembersAreListed() {
        UUID courseId = activeCourse();
        UUID student = UUID.randomUUID();
        enroll(courseId, student);

        assertThat(service.activeMembers(courseId))
                .extracting(CourseMembershipProjection::getUserId)
                .containsExactly(student);
    }

    private UUID activeCourse() {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        return courseId;
    }

    private void enroll(final UUID courseId, final UUID studentId) {
        membershipRepository.saveAndFlush(new CourseMembershipProjection(courseId, studentId,
                ParticipantRole.STUDENT, Instant.now()));
    }
}
