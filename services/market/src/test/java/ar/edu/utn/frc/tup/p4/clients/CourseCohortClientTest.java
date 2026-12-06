package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * The three yes/no questions of {@link CourseCohortClient} (US-7343 T03) are answered from
 * {@link CourseCohortClient#findMembership}: each one asks with (cohort, user) in that order, whatever the order of
 * its own parameters, and an unavailable Cursos is never turned into {@code false}. The ids are distinct, so a swap
 * cannot go unnoticed.
 */
class CourseCohortClientTest {

    private static final String COURSE_ID = "course-1";
    private static final String USER_ID = "user-1";

    /** Every (cohort, user) pair the client was asked for. */
    private final List<List<String>> calls = new ArrayList<>();

    private CourseCohortClient answering(CohortMembership membership) {
        return new CourseCohortClient() {
            @Override
            public CohortMembership findMembership(String cohortId, String userId) {
                calls.add(List.of(cohortId, userId));
                return membership;
            }

            @Override
            public List<StudentCohortEnrollmentResponseDto> listStudentEnrollments(String studentId) {
                return List.of();
            }

            @Override
            public List<CourseCohortItemResponseDto> listProfessorCohorts(String professorId) {
                return List.of();
            }

            @Override
            public Optional<LocalDate> findCohortEndDate(String cohortId) {
                return Optional.empty();
            }

            @Override
            public CohortStudentRoster listCohortStudents(UUID organizationId, String courseId) {
                return CohortStudentRoster.unavailable();
            }
        };
    }

    private static CohortMembership member(MembershipRole role, Boolean canWrite) {
        return new CohortMembership(CohortStatus.ACTIVE, role, true, canWrite);
    }

    static Stream<Arguments> memberships() {
        return Stream.of(
                arguments(member(MembershipRole.STUDENT, false), true, false, false),
                arguments(member(MembershipRole.GESTOR, true), false, true, true),
                arguments(member(MembershipRole.PROFESSOR, true), false, true, true),
                arguments(member(MembershipRole.PROFESSOR, false), false, true, false),
                arguments(member(MembershipRole.PROFESSOR_READ_ONLY, false), false, true, false),
                arguments(new CohortMembership(CohortStatus.ACTIVE, null, false, false), false, false, false),
                arguments(CohortMembership.none(), false, false, false),
                // The three questions read the role only: the cohort status does not change them. Gating the market
                // by cohort status is US-7362, which must change these rows on purpose.
                arguments(new CohortMembership(CohortStatus.DRAFT, MembershipRole.STUDENT, true, false),
                        true, false, false),
                arguments(new CohortMembership(CohortStatus.ARCHIVED, MembershipRole.PROFESSOR, true, true),
                        false, true, true),
                arguments(new CohortMembership(null, MembershipRole.GESTOR, true, true), false, true, true));
    }

    @ParameterizedTest(name = "{0} -> enrolled {1}")
    @MethodSource("memberships")
    @DisplayName("Only a STUDENT is enrolled; Cursos is asked with (course, student)")
    void isStudentEnrolled_membership_returnsExpectedBoolean(CohortMembership membership, boolean enrolled,
            boolean instructor, boolean write) {
        assertThat(answering(membership).isStudentEnrolled(COURSE_ID, USER_ID)).isEqualTo(enrolled);
        assertThat(calls).containsExactly(List.of(COURSE_ID, USER_ID));
    }

    @ParameterizedTest(name = "{0} -> instructor {2}")
    @MethodSource("memberships")
    @DisplayName("Only a staff role teaches the course; Cursos is asked with (course, user)")
    void isInstructorOfCourse_membership_returnsExpectedBoolean(CohortMembership membership, boolean enrolled,
            boolean instructor, boolean write) {
        assertThat(answering(membership).isInstructorOfCourse(USER_ID, COURSE_ID)).isEqualTo(instructor);
        assertThat(calls).containsExactly(List.of(COURSE_ID, USER_ID));
    }

    @ParameterizedTest(name = "{0} -> write {3}")
    @MethodSource("memberships")
    @DisplayName("Only GESTOR and PROFESSOR without can_write=false may write; Cursos is asked with (course, user)")
    void hasWriteAccess_membership_returnsExpectedBoolean(CohortMembership membership, boolean enrolled,
            boolean instructor, boolean write) {
        assertThat(answering(membership).hasWriteAccess(USER_ID, COURSE_ID)).isEqualTo(write);
        assertThat(calls).containsExactly(List.of(COURSE_ID, USER_ID));
    }

    @Test
    @DisplayName("An unavailable Cursos propagates the same exception and is never turned into false")
    void unavailableCursos_propagatesSameInstance() {
        CourseServiceUnavailableException unavailable =
                new CourseServiceUnavailableException(new IllegalStateException("x"));
        CourseCohortClient client = new CourseCohortClient() {
            @Override
            public CohortMembership findMembership(String cohortId, String userId) {
                throw unavailable;
            }

            @Override
            public List<StudentCohortEnrollmentResponseDto> listStudentEnrollments(String studentId) {
                throw unavailable;
            }

            @Override
            public List<CourseCohortItemResponseDto> listProfessorCohorts(String professorId) {
                throw unavailable;
            }

            @Override
            public Optional<LocalDate> findCohortEndDate(String cohortId) {
                throw unavailable;
            }

            @Override
            public CohortStudentRoster listCohortStudents(UUID organizationId, String courseId) {
                throw unavailable;
            }
        };

        Throwable enrollment = catchThrowable(() -> client.isStudentEnrolled(COURSE_ID, USER_ID));
        Throwable instructor = catchThrowable(() -> client.isInstructorOfCourse(USER_ID, COURSE_ID));
        Throwable write = catchThrowable(() -> client.hasWriteAccess(USER_ID, COURSE_ID));

        assertThat(enrollment).isSameAs(unavailable).hasMessage(CourseServiceUnavailableException.DEFAULT_MESSAGE);
        assertThat(instructor).isSameAs(unavailable);
        assertThat(write).isSameAs(unavailable);
    }
}
