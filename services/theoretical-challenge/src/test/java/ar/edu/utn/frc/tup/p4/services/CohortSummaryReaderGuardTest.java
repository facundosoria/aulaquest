package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Issue #169 - Quien lee el resumen de Teoricos de una cohorte ({@link CourseBankGuard#requireCohortSummaryReader}):
 * cada regla de acceso del contrato, en los dos
 * sentidos (HU18-CA3).
 */
class CohortSummaryReaderGuardTest {

    private static final UUID COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e10");
    private static final UUID USER = UUID.fromString("a0000169-0000-4000-8000-000000000001");

    private final G02Port courses = mock(G02Port.class);
    private final CourseBankGuard guard = new CourseBankGuard(courses);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = CohortRole.class, names = {"PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    @DisplayName("#169: un docente de la cohorte (PROFESSOR, PROFESSOR_READ_ONLY o GESTOR asignado) la lee")
    void aTeacherOfTheCohortReadsIt(final CohortRole role) {
        signedInAs("PROFESSOR");
        cohortAnswers(CohortLookup.member(new CohortMembership(COHORT, role, true, role != CohortRole.PROFESSOR_READ_ONLY)));

        assertThatCode(this::require).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("#169: un docente de la misma organizacion que no pertenece a la cohorte recibe 403")
    void aTeacherOutsideTheCohortIsForbidden() {
        signedInAs("PROFESSOR");
        cohortAnswers(CohortLookup.outsider());

        assertForbidden();
    }

    @Test
    @DisplayName("#169: un alumno de la cohorte no es docente: 403 aunque tenga el permiso")
    void aStudentOfTheCohortIsForbidden() {
        signedInAs("PROFESSOR");
        cohortAnswers(CohortLookup.member(new CohortMembership(COHORT, CohortRole.STUDENT, true, false)));

        assertForbidden();
    }

    @Test
    @DisplayName("#169: un docente asignado sin lectura en Cursos recibe 403")
    void aTeacherWithoutReadIsForbidden() {
        signedInAs("PROFESSOR");
        cohortAnswers(CohortLookup.member(new CohortMembership(COHORT, CohortRole.PROFESSOR, false, false)));

        assertForbidden();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    @DisplayName("#169: el ADMIN y el GESTOR sin asignacion leen cualquier cohorte de su organizacion")
    void anAdminOrManagerWithoutAssignmentReadsIt(final String role) {
        signedInAs(role);
        cohortAnswers(CohortLookup.outsider());

        assertThatCode(this::require).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PROFESSOR", "ADMIN", "GESTOR"})
    @DisplayName("#169: una cohorte inexistente o de otra organizacion da el mismo 404 a todos, ADMIN y GESTOR incluidos")
    void aMissingCohortIsNotFoundForEveryone(final String role) {
        signedInAs(role);
        cohortAnswers(CohortLookup.missing());

        assertThatThrownBy(this::require).isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
            assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(ex.getReason()).isEqualTo(CourseBankGuard.NO_COHORT);
        });
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    @DisplayName("#169: el ADMIN y el GESTOR tambien pasan por Cursos: si no responde, sale el 503")
    void coursesDownIsUnavailableEvenForAnAdmin(final String role) {
        signedInAs(role);
        final CoursesUnavailableException down = new CoursesUnavailableException(Duration.ofSeconds(30), null);
        when(courses.lookup(any(), any(), any())).thenThrow(down);

        assertThatThrownBy(this::require).isSameAs(down);
    }

    @Test
    @DisplayName("#169: un X-User-Id que no es UUID es una identidad rota, no una cohorte inexistente: 401 sin llamar a Cursos")
    void aNonUuidCallerIsUnauthorized() {
        signedInAs("ADMIN");

        assertThatThrownBy(() -> guard.requireCohortSummaryReader(TestOrganizations.PRIMARY, COHORT, "no-es-un-uuid"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(ex.getReason()).isEqualTo(CourseBankGuard.INVALID_CALLER);
                });
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("#169: sin autenticacion no hay rol de plataforma: un no miembro recibe 403")
    void withoutAuthenticationAnOutsiderIsForbidden() {
        cohortAnswers(CohortLookup.outsider());

        assertForbidden();
    }

    private void require() {
        guard.requireCohortSummaryReader(TestOrganizations.PRIMARY, COHORT, USER.toString());
    }

    private void cohortAnswers(final CohortLookup lookup) {
        when(courses.lookup(TestOrganizations.PRIMARY, COHORT, USER)).thenReturn(lookup);
    }

    private static void signedInAs(final String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken(USER.toString(), null, "ROLE_" + role));
    }

    private void assertForbidden() {
        assertThatThrownBy(this::require).isInstanceOfSatisfying(TheoryException.class, ex -> {
            assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(ex.code()).isEqualTo(TheoryErrorCode.FORBIDDEN);
        });
    }
}
