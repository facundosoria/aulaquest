package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Quien edita o simula la edicion de una pregunta: el curso del banco (o el autor si no tiene) o el del cuestionario si es copia. */
class ItemEditAccessTest {

    private static final String AUTHOR = "autor";
    private static final String COURSE_WRITER = "docente-del-curso";
    private static final UUID QUIZ = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();

    private final ContentRepository contents = mock(ContentRepository.class);
    private final ContentAccessGuard contentAccess = mock(ContentAccessGuard.class);
    private final ChallengeLifecycleService lifecycle = mock(ChallengeLifecycleService.class);
    private final CourseBankGuard courseBankGuard = mock(CourseBankGuard.class);
    private final ItemEditAccess access = new ItemEditAccess(contents, contentAccess, lifecycle,
            new BankItemAccess(courseBankGuard));

    @Test
    @DisplayName("Una pregunta del banco sin curso la edita su autor y a nadie mas se le muestra: 404")
    void bankQuestionWithoutCourseBelongsToItsAuthor() {
        final ItemEntity bank = item(1L, false);

        assertThatCode(() -> access.requireEditable(bank, AUTHOR)).doesNotThrowAnyException();
        assertNotFound(() -> access.requireEditable(bank, COURSE_WRITER));
        verifyNoInteractions(contentAccess, lifecycle);
    }

    @Test
    @DisplayName("Una pregunta del banco con curso la edita cualquier docente del curso que escriba, no solo su autor")
    void bankQuestionWithCourseBelongsToTheCourse() {
        final ItemEntity bank = item(8L, false);
        final UUID cohort = UUID.randomUUID();
        bank.setCourseCohortId(cohort);

        assertThatCode(() -> access.requireEditable(bank, COURSE_WRITER)).doesNotThrowAnyException();

        verify(courseBankGuard).requireItemWriter(eq(TestOrganizations.PRIMARY), eq(cohort), eq(COURSE_WRITER), any());
        verifyNoInteractions(contentAccess, lifecycle);
    }

    @Test
    @DisplayName("Una copia sigue al curso: quien escribe en el cuestionario la edita aunque no la haya hecho")
    void copyFollowsTheCourse() {
        final ItemEntity copy = item(2L, true);
        when(contents.findActiveIdsUsingItem(2L)).thenReturn(List.of(QUIZ));
        when(contentAccess.challengesWrittenBy(List.of(QUIZ), COURSE_WRITER)).thenReturn(Set.of(CHALLENGE));

        assertThatCode(() -> access.requireEditable(copy, COURSE_WRITER)).doesNotThrowAnyException();

        verify(lifecycle).requireActive(Set.of(CHALLENGE));
    }

    @Test
    @DisplayName("Una copia no se edita si el curso rechaza al docente: el rechazo del curso sale tal cual")
    void courseRejectionIsKept() {
        final ItemEntity copy = item(3L, true);
        when(contents.findActiveIdsUsingItem(3L)).thenReturn(List.of(QUIZ));
        when(contentAccess.challengesWrittenBy(List.of(QUIZ), COURSE_WRITER))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> access.requireEditable(copy, COURSE_WRITER))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(lifecycle, never()).requireActive(Set.of(CHALLENGE));
    }

    @Test
    @DisplayName("Un desafio dado de baja no se edita: el 409 del ciclo de vida sale tal cual")
    void deactivatedChallengeIsAConflict() {
        final ItemEntity copy = item(4L, true);
        when(contents.findActiveIdsUsingItem(4L)).thenReturn(List.of(QUIZ));
        when(contentAccess.challengesWrittenBy(List.of(QUIZ), AUTHOR)).thenReturn(Set.of(CHALLENGE));
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT)).when(lifecycle).requireActive(Set.of(CHALLENGE));

        assertThatThrownBy(() -> access.requireEditable(copy, AUTHOR))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("Simular la edicion aplica las mismas reglas del curso pero sin tomar el lock del desafio")
    void simulatingDoesNotLockTheChallenge() {
        final ItemEntity copy = item(7L, true);
        when(contents.findActiveIdsUsingItem(7L)).thenReturn(List.of(QUIZ));
        when(contentAccess.challengesWrittenBy(List.of(QUIZ), COURSE_WRITER)).thenReturn(Set.of(CHALLENGE));

        assertThatCode(() -> access.requireSimulable(copy, COURSE_WRITER)).doesNotThrowAnyException();

        verify(lifecycle).requireNotDeactivated(Set.of(CHALLENGE));
        verify(lifecycle, never()).requireActive(Set.of(CHALLENGE));
        when(contentAccess.challengesWrittenBy(List.of(QUIZ), "otro"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        assertNotFound(() -> access.requireSimulable(copy, "otro"));
    }

    @Test
    @DisplayName("Una copia que ningun cuestionario usa ya vuelve a ser de su autor")
    void unusedCopyFallsBackToItsAuthor() {
        final ItemEntity copy = item(5L, true);
        when(contents.findActiveIdsUsingItem(5L)).thenReturn(List.of());

        assertThatCode(() -> access.requireEditable(copy, AUTHOR)).doesNotThrowAnyException();
        assertNotFound(() -> access.requireEditable(copy, COURSE_WRITER));
        verifyNoInteractions(contentAccess, lifecycle);
    }

    @Test
    @DisplayName("Un cuestionario de la lista que rechaza al docente alcanza para rechazar la edicion")
    void oneRejectingQuizIsEnough() {
        final ItemEntity copy = item(6L, true);
        final UUID other = UUID.randomUUID();
        when(contents.findActiveIdsUsingItem(6L)).thenReturn(List.of(QUIZ, other));
        when(contentAccess.challengesWrittenBy(List.of(QUIZ, other), COURSE_WRITER))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));

        assertNotFound(() -> access.requireEditable(copy, COURSE_WRITER));
        verifyNoInteractions(lifecycle);
    }

    private static ItemEntity item(final long id, final boolean copy) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR, Instant.now());
        item.setId(id);
        if (copy) {
            item.setSourceItemId(99L);
        }
        return item;
    }

    private static void assertNotFound(final Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
