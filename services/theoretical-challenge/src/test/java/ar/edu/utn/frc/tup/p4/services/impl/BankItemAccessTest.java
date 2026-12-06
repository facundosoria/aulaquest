package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Quien lee o cambia una pregunta del banco: su curso, o su autor si no tiene curso. */
class BankItemAccessTest {

    private static final String AUTHOR = "autor";
    private static final String COLLEAGUE = "colega";
    private static final UUID COHORT = UUID.randomUUID();

    private final CourseBankGuard guard = mock(CourseBankGuard.class);
    private final BankItemAccess access = new BankItemAccess(guard);

    @Test
    @DisplayName("Una pregunta sin curso es de su autor: otro docente recibe el 404 y Cursos no se consulta")
    void withoutCourseItBelongsToItsAuthor() {
        final ItemEntity item = item(null);

        assertThatCode(() -> access.requireReadable(item, AUTHOR)).doesNotThrowAnyException();
        assertThatCode(() -> access.requireWritable(item, AUTHOR)).doesNotThrowAnyException();
        assertThatThrownBy(() -> access.requireReadable(item, COLLEAGUE)).isInstanceOf(OwnershipDeniedException.class);
        assertThatThrownBy(() -> access.requireWritable(item, COLLEAGUE)).isInstanceOf(OwnershipDeniedException.class);
        verifyNoInteractions(guard);
    }

    @Test
    @DisplayName("Una pregunta con curso la decide Cursos, sea quien sea su autor")
    void withCourseItBelongsToTheCourse() {
        final ItemEntity item = item(COHORT);

        access.requireReadable(item, COLLEAGUE);
        access.requireWritable(item, COLLEAGUE);

        verify(guard).requireItemReader(eq(TestOrganizations.PRIMARY), eq(COHORT), eq(COLLEAGUE), any());
        verify(guard).requireItemWriter(eq(TestOrganizations.PRIMARY), eq(COHORT), eq(COLLEAGUE), any());
    }

    @Test
    @DisplayName("Quien no es docente del curso recibe el 404 de una pregunta que no existe")
    @SuppressWarnings("unchecked")
    void aStrangerGetsTheNotFoundOfAMissingQuestion() {
        final ItemEntity item = item(COHORT);
        access.requireReadable(item, COLLEAGUE);
        final ArgumentCaptor<Supplier<? extends RuntimeException>> hidden = ArgumentCaptor.forClass(Supplier.class);
        verify(guard).requireItemReader(any(), any(), any(), hidden.capture());

        assertThat(hidden.getValue().get()).isInstanceOfSatisfying(OwnershipDeniedException.class,
                ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("no existe la pregunta 1");
                });
    }

    private static ItemEntity item(final UUID cohort) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR, Instant.now());
        item.setId(1L);
        item.setCourseCohortId(cohort);
        return item;
    }
}
