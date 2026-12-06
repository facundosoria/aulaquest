package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU51 (CI-54): la cohorte de un contenido sale de Cursos, no del pedido, y no cambia al recomponer.
 */
@ExtendWith(MockitoExtension.class)
class CourseCohortBindingTest {

    private static final UUID TEACHER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private static final UUID CHALLENGE = UUID.randomUUID();

    private static final UUID COHORT = UUID.randomUUID();

    @Mock
    private ContentRepository contents;

    @Mock
    private G02Port courses;

    @InjectMocks
    private CourseCohortBinding binding;

    @ParameterizedTest(name = "HU51: {0} con escritura compone en la cohorte")
    @EnumSource(value = CohortRole.class, names = {"PROFESSOR", "GESTOR"})
    void aTeacherWithWriteAccessBindsTheCohort(final CohortRole role) {
        // El mismo criterio que CourseBankGuard.requireWriter (HU111).
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(new CohortMembership(COHORT, role, true, true)));

        assertThat(binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, COHORT)).isEqualTo(COHORT);
    }

    @ParameterizedTest(name = "HU51: {0} no compone en la cohorte (403), aunque Cursos le diera escritura")
    @EnumSource(value = CohortRole.class, names = {"PROFESSOR_READ_ONLY", "STUDENT"})
    void aRoleThatDoesNotWriteIsForbidden(final CohortRole role) {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(new CohortMembership(COHORT, role, true, true)));

        assertForbidden();
    }

    @Test
    @DisplayName("HU51: un profesor sin lectura en la cohorte no compone en ella (403)")
    void aTeacherWithoutReadAccessIsForbidden() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR, false, true)));

        assertForbidden();
    }

    @Test
    @DisplayName("HU51: un docente de solo lectura no compone en la cohorte (403)")
    void aReadOnlyTeacherIsForbidden() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR_READ_ONLY, true, false)));

        assertForbidden();
    }

    @Test
    @DisplayName("HU51: un alumno de la cohorte no compone en ella (403)")
    void aStudentIsForbidden() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.STUDENT, true, true)));

        assertForbidden();
    }

    @Test
    @DisplayName("HU51: quien no pertenece, o una cohorte inexistente o archivada (Cursos no la da como activa), da 403")
    void aNonMemberIsForbidden() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.empty());

        assertForbidden();
    }

    @Test
    @DisplayName("HU51: un id de profesor que no es UUID no puede pertenecer a nada, y no se le pregunta a Cursos")
    void aNonUuidTeacherIsForbiddenWithoutAskingCourses() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, "prof-42", CHALLENGE, COHORT))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_NOT_MEMBER));
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("HU51 (HU23): si Cursos no responde, el 503 se propaga y no se supone la pertenencia")
    void coursesUnavailablePropagates() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());
        when(courses.membershipOf(any(), any(), any())).thenThrow(new CoursesUnavailableException(Duration.ofSeconds(5), null));

        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, COHORT))
                .isInstanceOf(CoursesUnavailableException.class);
    }

    @Test
    @DisplayName("HU51: sin cohorte y sin contenido anterior, el contenido queda sin curso y no se le pregunta a Cursos")
    void withoutACohortTheContentHasNoCourse() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.empty());

        assertThat(binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, null)).isNull();
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("HU51: la recomposicion conserva la cohorte del desafio aunque el pedido no la traiga")
    void aRecompositionKeepsTheCohort() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(previous(COHORT)));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)));

        assertThat(binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, null)).isEqualTo(COHORT);
        assertThat(binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, COHORT)).isEqualTo(COHORT);
    }

    @Test
    @DisplayName("HU51: recomponer sin escritura en la cohorte heredada da 403, aunque el pedido no traiga cohorte")
    void aRecompositionWithoutWriteAccessIsForbidden() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(previous(COHORT)));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR_READ_ONLY, true, false)));

        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, null))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_NOT_MEMBER));
    }

    @Test
    @DisplayName("HU51: recomponer en una cohorte que ya no da como activa (dado de baja o curso archivado) da 403")
    void aRecompositionAfterLosingTheCohortIsForbidden() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(previous(COHORT)));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, COHORT))
                .isInstanceOf(TheoryException.class);
    }

    @Test
    @DisplayName("HU51: recomponer un desafio sin curso sigue sin preguntarle a Cursos")
    void aRecompositionWithoutCohortDoesNotAskCourses() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(previous(null)));

        assertThat(binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, null)).isNull();
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("HU51: un contenido anterior dado de baja sigue diciendo el curso del desafio: se hereda y otro es 409")
    void aDeletedPreviousContentStillBindsTheChallenge() {
        final ContentEntity deleted = previous(COHORT);
        deleted.markDeleted(Instant.now());
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(deleted));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, TEACHER)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)));

        assertThat(binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, null)).isEqualTo(COHORT);
        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, UUID.randomUUID()))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH));
    }

    @Test
    @DisplayName("HU51: un contenido anterior sin cohorte no acepta una despues (409), ni le pregunta a Cursos")
    void aPreviousContentWithoutCohortCannotTakeOneLater() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(previous(null)));

        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, COHORT))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH);
                    assertThat(ex.getReason()).isEqualTo(CourseCohortBinding.MISMATCH);
                });
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("HU51: un contenido anterior sin cohorte y sin cohorte pedida sigue sin curso")
    void aPreviousContentWithoutCohortStaysWithoutOne() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(previous(null)));

        assertThat(binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, null)).isNull();
    }

    @Test
    @DisplayName("HU51: recomponer con otra cohorte es un conflicto (409)")
    void aRecompositionWithAnotherCohortIsAConflict() {
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(previous(COHORT)));

        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, UUID.randomUUID()))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH);
                    assertThat(ex.getReason()).isEqualTo(CourseCohortBinding.MISMATCH);
                });
    }

    private void assertForbidden() {
        assertThatThrownBy(() -> binding.resolve(TestOrganizations.PRIMARY, TEACHER.toString(), CHALLENGE, COHORT))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_NOT_MEMBER);
                    assertThat(ex.getStatusCode().value()).isEqualTo(403);
                    assertThat(ex.getReason()).isEqualTo(CourseCohortBinding.NOT_MEMBER);
                });
    }

    private static ContentEntity previous(final UUID cohort) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER.toString(), Instant.now());
        content.setCourseCohortId(cohort);
        return content;
    }
}
