package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU111 - Quien es docente de un curso para su banco, segun lo que responde Cursos.
 */
class CourseBankGuardTest {

    private static final UUID COURSE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID USER = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final G02Port courses = mock(G02Port.class);
    private final CourseBankGuard guard = new CourseBankGuard(courses);

    @Test
    @DisplayName("HU111 CA4 - un profesor con escritura lee y carga en el banco del curso")
    void professorReadsAndWrites() {
        member(CohortRole.PROFESSOR, true);

        assertThatCode(() -> guard.requireReader(TestOrganizations.PRIMARY, COURSE, USER.toString())).doesNotThrowAnyException();
        assertThatCode(() -> guard.requireWriter(TestOrganizations.PRIMARY, COURSE, USER.toString())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU111 CA4 - un profesor de solo lectura lee pero no carga")
    void readOnlyProfessorOnlyReads() {
        member(CohortRole.PROFESSOR_READ_ONLY, false);

        assertThatCode(() -> guard.requireReader(TestOrganizations.PRIMARY, COURSE, USER.toString())).doesNotThrowAnyException();
        assertForbidden(() -> guard.requireWriter(TestOrganizations.PRIMARY, COURSE, USER.toString()));

        // Aunque Cursos le mandara escritura: el rol de solo lectura no carga preguntas.
        member(CohortRole.PROFESSOR_READ_ONLY, true);
        assertForbidden(() -> guard.requireWriter(TestOrganizations.PRIMARY, COURSE, USER.toString()));
    }

    @Test
    @DisplayName("HU111 CA4 - el gestor del curso es docente: con escritura lee y carga, como en la composicion (HU51)")
    void gestorIsTeacher() {
        member(CohortRole.GESTOR, true);

        assertThatCode(() -> guard.requireReader(TestOrganizations.PRIMARY, COURSE, USER.toString())).doesNotThrowAnyException();
        assertThatCode(() -> guard.requireWriter(TestOrganizations.PRIMARY, COURSE, USER.toString())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU111 CA4 - un alumno o quien no pertenece no es docente del curso")
    void othersAreNotTeachers() {
        member(CohortRole.STUDENT, false);
        assertForbidden(() -> guard.requireReader(TestOrganizations.PRIMARY, COURSE, USER.toString()));

        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, USER)).thenReturn(Optional.empty());
        assertForbidden(() -> guard.requireWriter(TestOrganizations.PRIMARY, COURSE, USER.toString()));
    }

    @Test
    @DisplayName("HU111 CA4 - un usuario que no es un UUID no pertenece a ningun curso y no se le pregunta a Cursos")
    void nonUuidUserIsRejectedWithoutCallingCourses() {
        assertForbidden(() -> guard.requireReader(TestOrganizations.PRIMARY, COURSE, "teacher-one"));

        verify(courses, never()).membershipOf(eq(TestOrganizations.PRIMARY), any(), any());
    }

    @Test
    @DisplayName("A1-A7: solo PROFESSOR del curso con escritura puede corregir")
    void onlyWritingProfessorCorrects() {
        member(CohortRole.PROFESSOR, true);
        assertThatCode(() -> guard.requireCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString())).doesNotThrowAnyException();
        member(CohortRole.PROFESSOR, false);
        assertForbidden(() -> guard.requireCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        member(CohortRole.GESTOR, true);
        assertForbidden(() -> guard.requireCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        member(CohortRole.PROFESSOR_READ_ONLY, true);
        assertForbidden(() -> guard.requireCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString()));
    }

    @Test
    @DisplayName("Cuestionario del curso: quien no es docente recibe 404; el docente sin permiso, 403")
    void contentHidesItselfFromOutsidersAndForbidsTheRest() {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, USER)).thenReturn(Optional.empty());
        assertNotFound(() -> guard.requireContentReader(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        assertNotFound(() -> guard.requireContentWriter(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        assertNotFound(() -> guard.requireContentCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        assertNotFound(() -> guard.requireContentReader(TestOrganizations.PRIMARY, COURSE, "teacher-one"));
        member(CohortRole.STUDENT, false);
        assertNotFound(() -> guard.requireContentReader(TestOrganizations.PRIMARY, COURSE, USER.toString()));

        member(CohortRole.PROFESSOR_READ_ONLY, false);
        assertThatCode(() -> guard.requireContentReader(TestOrganizations.PRIMARY, COURSE, USER.toString()))
                .doesNotThrowAnyException();
        assertForbidden(() -> guard.requireContentWriter(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        assertForbidden(() -> guard.requireContentCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        member(CohortRole.GESTOR, true);
        assertThatCode(() -> guard.requireContentWriter(TestOrganizations.PRIMARY, COURSE, USER.toString()))
                .doesNotThrowAnyException();
        assertForbidden(() -> guard.requireContentCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString()));
        member(CohortRole.PROFESSOR, true);
        assertThatCode(() -> guard.requireContentCorrector(TestOrganizations.PRIMARY, COURSE, USER.toString()))
                .doesNotThrowAnyException();
    }

    private static void assertNotFound(final Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,
                ex -> org.assertj.core.api.Assertions.assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private void member(final CohortRole role, final boolean canWrite) {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, USER)).thenReturn(Optional.of(new CohortMembership(COURSE, role, true, canWrite)));
    }

    private static void assertForbidden(final Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOf(TheoryException.class)
                .hasMessageContaining(CourseBankGuard.REJECTION)
                .extracting("statusCode").isEqualTo(HttpStatus.FORBIDDEN);
    }
}
