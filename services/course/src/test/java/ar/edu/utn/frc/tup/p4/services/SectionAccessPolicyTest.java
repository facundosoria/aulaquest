package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import ar.edu.utn.frc.tup.p4.services.courseCohort.ArchivedCohortGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SectionAccessPolicyTest {

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @InjectMocks
    private SectionAccessPolicy policy;

    @Test
    void requireActiveCohortReturnsTheCohort() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        assertEquals(cohort, policy.requireActiveCohort(cohortId));
    }

    @Test
    void requireActiveCohortThrowsNotFound() {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> policy.requireActiveCohort(cohortId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND, ((CourseException) ex).getCode());
    }

    @Test
    void assignedManagerCanWrite() {
        UUID cohortId = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(user), anyCollection())).thenReturn(true);

        policy.assertCanWrite(cohortId, user);
    }

    @Test
    void unassignedManagerCannotWrite() {
        UUID cohortId = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(user), anyCollection())).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> policy.assertCanWrite(cohortId, user));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void adminWithGlobalContentScopeCanWriteWithoutAssignment() {
        UUID cohortId = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(user), anyCollection())).thenReturn(false);
        when(membershipResolver.canWriteAnyCohortContent()).thenReturn(true);

        policy.assertCanWrite(cohortId, user);
    }

    @Test
    void assignedProfessorCanWrite() {
        UUID cohortId = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(user), anyCollection())).thenReturn(true);

        policy.assertCanWrite(cohortId, user);
    }

    @Test
    void unauthorizedUserCannotWrite() {
        UUID cohortId = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(user), anyCollection())).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> policy.assertCanWrite(cohortId, user));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void teacherViewerRecognizesAdminAndAssignedStaff() {
        UUID cohortId = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        UUID professor = UUID.randomUUID();
        when(membershipResolver.canReadAnyCohort()).thenReturn(true);
        assertTrue(policy.isTeacherViewer(cohortId, admin));

        when(membershipResolver.canReadAnyCohort()).thenReturn(false);
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professor)).thenReturn(true);
        assertTrue(policy.isTeacherViewer(cohortId, professor));
    }

    @Test
    void teacherViewerRejectsStrangers() {
        UUID cohortId = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        when(membershipResolver.canReadAnyCohort()).thenReturn(false);
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, stranger)).thenReturn(false);

        assertFalse(policy.isTeacherViewer(cohortId, stranger));
    }

    @Test
    void studentViewerReflectsActiveValidatedEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndStatusAndActiveTrue(
                cohortId, student, EnrollmentStatus.VALIDATED)).thenReturn(true);
        assertTrue(policy.isStudentViewer(cohortId, student));

        UUID other = UUID.randomUUID();
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndStatusAndActiveTrue(
                cohortId, other, EnrollmentStatus.VALIDATED)).thenReturn(false);
        assertFalse(policy.isStudentViewer(cohortId, other));
    }

    @Test
    void studentViewerRejectsPendingEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        // Una matrícula PENDING (auto-inscripción fuera del roster) sigue activa,
        // pero la consulta scopeada a VALIDATED no la encuentra.
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndStatusAndActiveTrue(
                cohortId, student, EnrollmentStatus.VALIDATED)).thenReturn(false);

        assertFalse(policy.isStudentViewer(cohortId, student));
    }

    @Test
    void studentViewerRejectsRejectedEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        // Una matrícula REJECTED puede seguir con active=true, pero la consulta
        // scopeada a VALIDATED no la encuentra.
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndStatusAndActiveTrue(
                cohortId, student, EnrollmentStatus.VALIDATED)).thenReturn(false);

        assertFalse(policy.isStudentViewer(cohortId, student));
    }

    @Test
    void assertCanWriteRejectsArchivedCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(user), anyCollection())).thenReturn(true);
        when(courseCohortRepository.existsByIdAndStatus(cohortId, CohortStatus.ARCHIVED)).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> policy.assertCanWrite(cohortId, user));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals(ArchivedCohortGuard.READ_ONLY_MESSAGE, ex.getReason());
        assertTrue(ex instanceof CourseException);
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_ARCHIVED, ((CourseException) ex).getCode());
    }
}
