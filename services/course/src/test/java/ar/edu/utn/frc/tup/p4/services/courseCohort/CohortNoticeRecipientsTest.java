package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Who a cohort-wide notice is addressed to (#136). */
@ExtendWith(MockitoExtension.class)
class CohortNoticeRecipientsTest {

    private static final UUID COHORT_ID = UUID.randomUUID();

    private static final UUID ACTOR = UUID.randomUUID();

    private static final UUID PROFESSOR = UUID.randomUUID();

    private static final UUID READ_ONLY = UUID.randomUUID();

    private static final UUID STUDENT = UUID.randomUUID();

    @Mock
    private CourseCohortProfessorRepository professorRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    private CohortNoticeRecipients recipients;

    @BeforeEach
    void setUp() {
        recipients = new CohortNoticeRecipients(professorRepository, enrollmentRepository);
        CourseCohort cohort = new CourseCohort();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(COHORT_ID)).thenReturn(List.of(
                new CourseCohortProfessor(cohort, ACTOR, CohortProfessorRole.GESTOR),
                new CourseCohortProfessor(cohort, PROFESSOR, CohortProfessorRole.PROFESSOR),
                new CourseCohortProfessor(cohort, READ_ONLY, CohortProfessorRole.PROFESSOR_READ_ONLY)));
    }

    @Test
    void anActivationIsForTheWholeStaffButTheActor() {
        assertEquals(List.of(PROFESSOR, READ_ONLY), recipients.staff(COHORT_ID, ACTOR));
        verifyNoInteractions(enrollmentRepository);
    }

    @Test
    void anArchiveIsAlsoForTheEnrolledStudents() {
        when(enrollmentRepository.findValidatedStudentIds(COHORT_ID)).thenReturn(List.of(STUDENT));

        assertEquals(List.of(PROFESSOR, READ_ONLY, STUDENT), recipients.staffAndStudents(COHORT_ID, ACTOR));
    }

    @Test
    void aPersonWhoIsStaffAndStudentIsAddressedOnce() {
        when(enrollmentRepository.findValidatedStudentIds(COHORT_ID)).thenReturn(List.of(PROFESSOR, STUDENT));

        assertEquals(List.of(PROFESSOR, READ_ONLY, STUDENT), recipients.staffAndStudents(COHORT_ID, ACTOR));
    }

    @Test
    void withoutAnActorNobodyIsLeftOut() {
        assertEquals(List.of(ACTOR, PROFESSOR, READ_ONLY), recipients.staff(COHORT_ID, null));
    }
}
