package com.utn.socialnotifications.chat.teacher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.UserDirectoryPort;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Historical teacher-student link over the projection (HU3/4, T01).
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/4 / T01 — Teacher-student relationship")
class TeacherStudentRelationshipServiceTest {

    @Autowired
    private TeacherStudentRelationshipService relationship;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @MockitoBean
    private UserDirectoryPort directoryPort;

    @BeforeEach
    void setUp() {
        when(directoryPort.byIds(any(), any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("A teacher and a student who shared a course are linked, even ended")
    void aSharedCourseLinksThem() {
        UUID courseId = archivedCourse();
        UUID teacher = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        enroll(courseId, teacher, ParticipantRole.PROFESSOR);
        enroll(courseId, student, ParticipantRole.STUDENT);

        assertThat(relationship.linked(teacher, student)).isTrue();
        assertThat(relationship.historicalCourse(teacher, student)).contains(courseId);
        Optional<CourseSnapshot> snapshot = relationship.snapshotFor(teacher, student);
        assertThat(snapshot).isPresent();
        assertThat(snapshot.orElseThrow().id()).isEqualTo(courseId);
        assertThat(snapshot.orElseThrow().phase()).isEqualTo(CoursePhase.ARCHIVED);
    }

    @Test
    @DisplayName("A teacher who never taught a student is not linked")
    void aStrangerIsNotLinked() {
        assertThat(relationship.linked(UUID.randomUUID(), UUID.randomUUID())).isFalse();
        assertThat(relationship.snapshotFor(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("The students of a teacher are listed with their linking course")
    void studentsOfATeacherAreListed() {
        UUID courseId = activeCourse();
        UUID teacher = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        enroll(courseId, teacher, ParticipantRole.PROFESSOR);
        enroll(courseId, first, ParticipantRole.STUDENT);
        enroll(courseId, second, ParticipantRole.STUDENT);

        assertThat(relationship.studentsOf(teacher, null, null, null, com.utn.socialnotifications.support.Organizations.ORG_A))
                .extracting(TeacherStudentView::userId)
                .containsExactlyInAnyOrder(first, second);
        assertThat(relationship.studentsOf(teacher, null, null, null, com.utn.socialnotifications.support.Organizations.ORG_A))
                .allMatch(view -> courseId.equals(view.courseId()) && view.status() == CourseStatus.ACTIVE);
    }

    private UUID activeCourse() {
        return course(CourseStatus.ACTIVE);
    }

    private UUID archivedCourse() {
        return course(CourseStatus.ARCHIVED);
    }

    private UUID course(final CourseStatus status) {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, status, Instant.now()));
        return courseId;
    }

    private void enroll(final UUID courseId, final UUID userId, final ParticipantRole role) {
        membershipRepository.saveAndFlush(new CourseMembershipProjection(courseId, userId, role, Instant.now()));
    }

    @Test
    @DisplayName("Filter students by parent course and cohort and search query")
    void filterStudentsByParentCourseAndCohortAndQuery() {
        final UUID parentId = UUID.randomUUID();
        final UUID cohort1 = UUID.randomUUID();
        final UUID cohort2 = UUID.randomUUID();
        final Instant now = Instant.now();

        courseRepository.saveAndFlush(new CourseProjection(cohort1, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ACTIVE, now, parentId, "Grupo 1"));
        courseRepository.saveAndFlush(new CourseProjection(cohort2, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ACTIVE, now, parentId, "Grupo 2"));

        final UUID teacher = UUID.randomUUID();
        final UUID student1 = UUID.randomUUID();
        final UUID student2 = UUID.randomUUID();

        enroll(cohort1, teacher, ParticipantRole.PROFESSOR);
        enroll(cohort2, teacher, ParticipantRole.PROFESSOR);

        enroll(cohort1, student1, ParticipantRole.STUDENT);
        enroll(cohort2, student2, ParticipantRole.STUDENT);

        when(directoryPort.byIds(any(), any())).thenReturn(List.of(
                new com.utn.socialnotifications.chat.directory.DirectoryBatchEntry(student1, true, "Juan", "Perez", "STUDENT", "ACTIVE"),
                new com.utn.socialnotifications.chat.directory.DirectoryBatchEntry(student2, true, "Maria", "Gomez", "STUDENT", "ACTIVE")
        ));

        final List<TeacherStudentView> byParent = relationship.studentsOf(teacher, parentId, null, null, com.utn.socialnotifications.support.Organizations.ORG_A);
        assertThat(byParent).extracting(TeacherStudentView::userId).containsExactlyInAnyOrder(student1, student2);

        final List<TeacherStudentView> byCohort = relationship.studentsOf(teacher, null, cohort1, null, com.utn.socialnotifications.support.Organizations.ORG_A);
        assertThat(byCohort).extracting(TeacherStudentView::userId).containsExactly(student1);

        final List<TeacherStudentView> byQuery = relationship.studentsOf(teacher, parentId, null, "Perez", com.utn.socialnotifications.support.Organizations.ORG_A);
        assertThat(byQuery).extracting(TeacherStudentView::userId).containsExactly(student1);

        final List<TeacherStudentView> byInitial = relationship.studentsOf(teacher, parentId, null, "m", com.utn.socialnotifications.support.Organizations.ORG_A);
        assertThat(byInitial).extracting(TeacherStudentView::userId).containsExactly(student2);
    }

    @Test
    @DisplayName("Student names are resolved inside the teacher's organization")
    void studentNamesAreResolvedInTheTeachersOrganization() {
        UUID courseId = activeCourse();
        UUID teacher = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID organization = UUID.randomUUID();
        enroll(courseId, teacher, ParticipantRole.PROFESSOR);
        enroll(courseId, student, ParticipantRole.STUDENT);
        when(directoryPort.byIds(any(), eq(organization))).thenReturn(List.of(
                new com.utn.socialnotifications.chat.directory.DirectoryBatchEntry(student, true, "Ana", "Lopez",
                        "STUDENT", "ACTIVE")));

        assertThat(relationship.studentsOf(teacher, null, null, null, organization))
                .extracting(TeacherStudentView::firstNames)
                .containsExactly("Ana");
        verify(directoryPort, never()).byIds(any(), eq(com.utn.socialnotifications.support.Organizations.ORG_A));
    }

    @Test
    @DisplayName("Courses of a teacher are listed")
    void coursesOfTeacherAreListed() {
        final UUID parentId = UUID.randomUUID();
        final UUID cohort1 = UUID.randomUUID();
        final Instant now = Instant.now();
        courseRepository.saveAndFlush(new CourseProjection(cohort1, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ACTIVE, now, parentId, "Grupo 1"));

        final UUID teacher = UUID.randomUUID();
        enroll(cohort1, teacher, ParticipantRole.PROFESSOR);

        final List<TeacherCourseView> courses = relationship.coursesOf(teacher);
        assertThat(courses).hasSize(1);
        assertThat(courses.get(0).courseId()).isEqualTo(cohort1);
        assertThat(courses.get(0).parentCourseId()).isEqualTo(parentId);
        assertThat(courses.get(0).cohortName()).isEqualTo("Grupo 1");
    }

    @Test
    @DisplayName("Paginated students without text filter query only the requested page from directory")
    @SuppressWarnings("unchecked")
    void paginatedStudentsWithoutFilterResolveOnlyCurrentPageInDirectory() {
        final UUID courseId = activeCourse();
        final UUID teacher = UUID.randomUUID();
        final UUID student1 = UUID.randomUUID();
        final UUID student2 = UUID.randomUUID();
        final UUID student3 = UUID.randomUUID();

        enroll(courseId, teacher, ParticipantRole.PROFESSOR);
        enroll(courseId, student1, ParticipantRole.STUDENT);
        enroll(courseId, student2, ParticipantRole.STUDENT);
        enroll(courseId, student3, ParticipantRole.STUDENT);

        final PageRequest pageable = PageRequest.of(
                0,
                2,
                Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.asc("courseId"), Sort.Order.asc("userId")));

        final Page<TeacherStudentView> page = relationship.studentsOf(
                teacher, null, null, null, Organizations.ORG_A, pageable);

        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getTotalPages()).isEqualTo(2);

        final ArgumentCaptor<List<UUID>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(directoryPort).byIds(idsCaptor.capture(), eq(Organizations.ORG_A));
        assertThat(idsCaptor.getValue()).hasSize(2);
    }

    @Test
    @DisplayName("Paginated students with text filter and huge page number handle offset safely")
    void paginatedStudentsWithFilterAndHugePageNumberDoNotOverflow() {
        final UUID courseId = activeCourse();
        final UUID teacher = UUID.randomUUID();
        final UUID student1 = UUID.randomUUID();
        final UUID student2 = UUID.randomUUID();

        enroll(courseId, teacher, ParticipantRole.PROFESSOR);
        enroll(courseId, student1, ParticipantRole.STUDENT);
        enroll(courseId, student2, ParticipantRole.STUDENT);

        when(directoryPort.byIds(any(), any())).thenReturn(List.of(
                new com.utn.socialnotifications.chat.directory.DirectoryBatchEntry(
                        student1, true, "Juan", "Perez", "STUDENT", "ACTIVE"),
                new com.utn.socialnotifications.chat.directory.DirectoryBatchEntry(
                        student2, true, "Maria", "Gomez", "STUDENT", "ACTIVE")));

        final Page<TeacherStudentView> filteredPage = relationship.studentsOf(
                teacher, null, null, "Perez", Organizations.ORG_A, PageRequest.of(0, 10));
        assertThat(filteredPage.getContent()).extracting(TeacherStudentView::userId).containsExactly(student1);
        assertThat(filteredPage.getTotalElements()).isEqualTo(1);

        final Page<TeacherStudentView> hugePage = relationship.studentsOf(
                teacher, null, null, "Perez", Organizations.ORG_A, PageRequest.of(Integer.MAX_VALUE, 100));
        assertThat(hugePage.getContent()).isEmpty();
        assertThat(hugePage.getTotalElements()).isEqualTo(1);
    }
}