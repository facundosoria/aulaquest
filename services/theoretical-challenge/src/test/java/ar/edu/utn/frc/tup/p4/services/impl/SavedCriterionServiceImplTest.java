package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionRequest;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionVersionEntity;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionVersionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * D24 T-R4 / H-39 - La clave de un criterio es unica entre los vivos del curso, tambien al editar, y el conteo va
 * despues del lock del curso para que dos pedidos a la vez no pasen los dos.
 */
class SavedCriterionServiceImplTest {

    private static final UUID ORGANIZATION = UUID.fromString("5a1d0c2e-0000-4000-8000-000000000001");
    private static final UUID COURSE = UUID.fromString("5a1d0c2e-0000-4000-8000-000000000002");
    private static final UUID CRITERION = UUID.fromString("5a1d0c2e-0000-4000-8000-000000000003");
    private static final String TEACHER = "42";
    private static final SavedCriterionRequest REQUEST =
            new SavedCriterionRequest("concepto", "Concepto", "Explica que es una pila", null);

    private final SavedCriterionRepository criteria = mock(SavedCriterionRepository.class);
    private final SavedCriterionVersionRepository versions = mock(SavedCriterionVersionRepository.class);
    private final SavedCriterionWriter writer = mock(SavedCriterionWriter.class);
    private final CourseBankGuard guard = mock(CourseBankGuard.class);
    private final CourseLibraryLock courseLock = mock(CourseLibraryLock.class);
    private final SavedCriterionServiceImpl service =
            new SavedCriterionServiceImpl(criteria, versions, writer, guard, Clock.systemUTC(), courseLock);

    @Test
    @DisplayName("H-39: el alta toma el lock del curso antes de contar la clave")
    void createTakesTheCourseLockBeforeCountingTheKey() {
        when(versions.countLiveWithKey(ORGANIZATION, COURSE, LibraryKind.CRITERION, "concepto")).thenReturn(0L);
        when(writer.createNew(eq(ORGANIZATION), eq(COURSE), eq(LibraryKind.CRITERION), any(), eq(TEACHER)))
                .thenReturn(mock(SavedCriterionVersionEntity.class));

        service.create(LibraryKind.CRITERION, ORGANIZATION, COURSE, TEACHER, REQUEST);

        final var order = inOrder(courseLock, versions, writer);
        order.verify(courseLock).lockCourse(ORGANIZATION, COURSE);
        order.verify(versions).countLiveWithKey(ORGANIZATION, COURSE, LibraryKind.CRITERION, "concepto");
        order.verify(writer).createNew(eq(ORGANIZATION), eq(COURSE), eq(LibraryKind.CRITERION), any(), eq(TEACHER));
    }

    @Test
    @DisplayName("H-39: un alta con la clave de un criterio vivo es 409 y no escribe nada")
    void createRejectsATakenKey() {
        when(versions.countLiveWithKey(ORGANIZATION, COURSE, LibraryKind.CRITERION, "concepto")).thenReturn(1L);

        assertThatThrownBy(() -> service.create(LibraryKind.CRITERION, ORGANIZATION, COURSE, TEACHER, REQUEST))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(writer, never()).createNew(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("H-39: editar toma el lock del curso antes de revisar la clave y no cuenta al propio criterio")
    void updateLocksTheCourseBeforeCheckingTheKey() {
        when(versions.countLiveWithKeyExcept(ORGANIZATION, COURSE, LibraryKind.CRITERION, "concepto", CRITERION)).thenReturn(0L);
        when(writer.withText(eq(CRITERION), any(), eq(TEACHER), any()))
                .thenReturn(mock(SavedCriterionVersionEntity.class));

        service.update(LibraryKind.CRITERION, ORGANIZATION, COURSE, TEACHER, CRITERION, REQUEST);

        final var order = inOrder(courseLock, versions, writer);
        order.verify(courseLock).lockCourse(ORGANIZATION, COURSE);
        order.verify(writer).lockLive(ORGANIZATION, COURSE, LibraryKind.CRITERION, CRITERION);
        order.verify(versions).countLiveWithKeyExcept(ORGANIZATION, COURSE, LibraryKind.CRITERION, "concepto", CRITERION);
        order.verify(writer).withText(eq(CRITERION), any(), eq(TEACHER), any());
    }

    @Test
    @DisplayName("H-39: editar un criterio con la clave de otro criterio vivo del curso es 409 y no crea version")
    void updateRejectsTheKeyOfAnotherLiveCriterion() {
        when(versions.countLiveWithKeyExcept(ORGANIZATION, COURSE, LibraryKind.CRITERION, "concepto", CRITERION)).thenReturn(1L);

        assertThatThrownBy(() -> service.update(LibraryKind.CRITERION, ORGANIZATION, COURSE, TEACHER, CRITERION, REQUEST))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(writer, never()).withText(any(), any(), any(), any());
    }
}
