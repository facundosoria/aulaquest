package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** A1 y A7: la pertenencia al curso reemplaza al autor solo cuando existe cohorte. */
class ContentAccessGuardTest {
    private final G02Port courses = mock(G02Port.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final ContentAccessGuard guard = new ContentAccessGuard(new CourseBankGuard(courses),
            contents, mock(EvaluationRepository.class));

    @Test
    @DisplayName("A1: una copia del marketplace sin curso sigue limitada al autor")
    void noCourseKeepsAuthorFallback() {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor", Instant.now());
        assertThatCode(() -> guard.requireWriter(content, "autor")).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireReader(content, "otro")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> guard.requireCorrector(content, "otro")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @DisplayName("A1-A7: otro docente del curso puede corregir; el gestor solo puede editar el cuestionario")
    void courseMembershipReplacesVersionAuthor() {
        final UUID cohort = UUID.randomUUID();
        final UUID user = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor-original", Instant.now());
        content.setCourseCohortId(cohort);
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.PROFESSOR, true, true)));
        assertThatCode(() -> guard.requireCorrector(content, user.toString())).doesNotThrowAnyException();
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.GESTOR, true, true)));
        assertThatCode(() -> guard.requireWriter(content, user.toString())).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireCorrector(content, user.toString())).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @DisplayName("Un contenido sin curso de otro autor no se revela: 404 al leer, escribir y corregir")
    void foreignContentWithoutCourseIsHidden() {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor", Instant.now());
        for (final Runnable call : new Runnable[] {() -> guard.requireReader(content, "otro"),
                () -> guard.requireWriter(content, "otro"), () -> guard.requireCorrector(content, "otro")}) {
            assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                    ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        }
    }

    @Test
    @DisplayName("Un docente del curso de solo lectura ve el cuestionario pero no lo edita ni lo corrige: 403")
    void readOnlyTeacherSeesButCannotWrite() {
        final UUID cohort = UUID.randomUUID();
        final UUID user = UUID.randomUUID();
        final ContentEntity content = courseContent(cohort);
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.PROFESSOR_READ_ONLY, true, false)));

        assertThatCode(() -> guard.requireReader(content, user.toString())).doesNotThrowAnyException();
        for (final Runnable call : new Runnable[] {() -> guard.requireWriter(content, user.toString()),
                () -> guard.requireCorrector(content, user.toString())}) {
            assertThatThrownBy(call::run).hasMessageContaining(CourseBankGuard.REJECTION);
        }
    }

    @Test
    @DisplayName("El ADMIN lee todo el cuestionario, con o sin curso, pero no lo edita ni lo corrige: 403")
    void adminReadsButNeverWrites() {
        final UUID cohort = UUID.randomUUID();
        final ContentEntity inCourse = courseContent(cohort);
        final ContentEntity withoutCourse = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor", Instant.now());
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("admin", "n/a", "ROLE_ADMIN"));
        try {
            assertThatCode(() -> guard.requireReader(inCourse, "admin")).doesNotThrowAnyException();
            assertThatCode(() -> guard.requireReader(withoutCourse, "admin")).doesNotThrowAnyException();
            for (final ContentEntity content : new ContentEntity[] {inCourse, withoutCourse}) {
                assertThatThrownBy(() -> guard.requireWriter(content, "admin"))
                        .isInstanceOfSatisfying(OwnershipDeniedException.class,
                                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
                assertThatThrownBy(() -> guard.requireContentEditor(content, "admin"))
                        .isInstanceOfSatisfying(OwnershipDeniedException.class,
                                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
                assertThatThrownBy(() -> guard.requireCorrector(content, "admin"))
                        .isInstanceOfSatisfying(OwnershipDeniedException.class,
                                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
            }
            verifyNoInteractions(courses);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @DisplayName("challengesWrittenBy devuelve cada desafio una vez y rechaza si el docente no ve algun cuestionario")
    void challengesWrittenByChecksEveryQuiz() {
        final UUID cohort = UUID.randomUUID();
        final UUID user = UUID.randomUUID();
        final UUID challenge = UUID.randomUUID();
        final ContentEntity first = courseContent(cohort);
        final ContentEntity second = courseContent(cohort);
        first.setChallengeId(challenge);
        second.setChallengeId(challenge);
        when(contents.findById(first.getId())).thenReturn(Optional.of(first));
        when(contents.findById(second.getId())).thenReturn(Optional.of(second));
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.GESTOR, true, true)));

        assertThat(guard.challengesWrittenBy(List.of(first.getId(), second.getId()), user.toString()))
                .containsExactly(challenge);

        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.empty());
        // El banco no revela que el contenido existe: el rechazo sigue siendo 404 (HU11).
        assertThatThrownBy(() -> guard.challengesWrittenBy(List.of(first.getId(), second.getId()), user.toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("F-02: un colega docente de la cohorte lee y edita el contenido de otro autor")
    void cohortColleagueReadsAndWrites() {
        final UUID cohort = UUID.randomUUID();
        final UUID user = UUID.randomUUID();
        final ContentEntity content = cohortContent(cohort, "autor-original");
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.PROFESSOR, true, true)));

        assertThatCode(() -> guard.requireReader(content, user.toString())).doesNotThrowAnyException();
        assertThatCode(() -> guard.requireContentEditor(content, user.toString())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("F-02: un docente de otra cohorte no escribe ni lee: 404 en los dos, no se revela que existe (HU11)")
    void teacherOfAnotherCohortCannotWrite() {
        final UUID cohort = UUID.randomUUID();
        final UUID user = UUID.randomUUID();
        final ContentEntity content = cohortContent(cohort, "autor-original");
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> guard.requireContentEditor(content, user.toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> guard.requireReader(content, user.toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("F-02: el autor que dejo de ensenar la cohorte ya no edita su propio contenido")
    void authorWhoLeftTheCohortCannotWrite() {
        final UUID cohort = UUID.randomUUID();
        final UUID author = UUID.randomUUID();
        final ContentEntity content = cohortContent(cohort, author.toString());
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, author)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> guard.requireContentEditor(content, author.toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("F-02: un GESTOR sin asignacion tampoco ve ni edita el contenido de la cohorte (404)")
    void unassignedGestorGetsNotFound() {
        final UUID cohort = UUID.randomUUID();
        final UUID user = UUID.randomUUID();
        final ContentEntity content = cohortContent(cohort, "autor-original");
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> guard.requireContentEditor(content, user.toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("F-02: un GESTOR asignado con escritura edita el contenido de la cohorte")
    void assignedGestorWrites() {
        final UUID cohort = UUID.randomUUID();
        final UUID user = UUID.randomUUID();
        final ContentEntity content = cohortContent(cohort, "autor-original");
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, user)).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.GESTOR, true, true)));

        assertThatCode(() -> guard.requireContentEditor(content, user.toString())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("F-02: el contenido de otra cohorte se copia, no se edita: la copia es de la cohorte destino")
    void aCopiedContentIsEditableOnlyByTheDestinationCohort() {
        final UUID sourceCohort = UUID.randomUUID();
        final UUID destinationCohort = UUID.randomUUID();
        final UUID destinationTeacher = UUID.randomUUID();
        final UUID sourceTeacher = UUID.randomUUID();
        final ContentEntity original = cohortContent(sourceCohort, sourceTeacher.toString());
        // Lo mismo que hace JpaContentMarketplace.copy con destination_course_cohort_id.
        final ContentEntity copy = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(),
                destinationTeacher.toString(), Instant.now());
        copy.setCourseCohortId(destinationCohort);
        copy.assignOwnership(destinationCohort, destinationTeacher.toString());
        when(courses.membershipOf(TestOrganizations.PRIMARY, destinationCohort, destinationTeacher))
                .thenReturn(Optional.of(new CohortMembership(destinationCohort, CohortRole.PROFESSOR, true, true)));
        when(courses.membershipOf(TestOrganizations.PRIMARY, sourceCohort, destinationTeacher))
                .thenReturn(Optional.empty());
        when(courses.membershipOf(TestOrganizations.PRIMARY, destinationCohort, sourceTeacher))
                .thenReturn(Optional.empty());

        assertThatCode(() -> guard.requireContentEditor(copy, destinationTeacher.toString()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireContentEditor(original, destinationTeacher.toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> guard.requireContentEditor(copy, sourceTeacher.toString()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private static ContentEntity cohortContent(final UUID cohort, final String author) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), author,
                Instant.now());
        content.assignOwnership(cohort, author);
        return content;
    }

    private ContentEntity courseContent(final UUID cohort) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor-original", Instant.now());
        content.setCourseCohortId(cohort);
        return content;
    }
}
