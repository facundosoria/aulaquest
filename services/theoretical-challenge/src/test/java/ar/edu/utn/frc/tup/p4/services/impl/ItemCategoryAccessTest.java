package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** BAN-07 - Quien ve y quien cambia una categoria del curso o personal. */
class ItemCategoryAccessTest {

    private static final UUID ORG = TestOrganizations.PRIMARY;
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID OTHER_COURSE = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final String AUTHOR = "author-ban07";
    private static final String COLLEAGUE = "colleague-ban07";

    private final ItemCategoryRepository categories = mock(ItemCategoryRepository.class);
    private final CourseBankGuard guard = mock(CourseBankGuard.class);
    private final ItemCategoryAccess access = new ItemCategoryAccess(categories, guard);

    @Test
    @DisplayName("BAN-07 - un colega que escribe en el curso puede cambiar la categoria del curso")
    void colleagueWriterGetsTheCourseCategory() {
        final ItemCategoryEntity course = stored(1L, COURSE, AUTHOR);

        assertThat(access.writable(ORG, 1L, COLLEAGUE)).isSameAs(course);
        verify(guard).requireItemWriter(eq(ORG), eq(COURSE), eq(COLLEAGUE), any());
    }

    @Test
    @DisplayName("BAN-07 - el 403 de un docente de solo lectura sobre la categoria del curso no se esconde")
    void readOnlyTeacherIsRejected() {
        stored(1L, COURSE, AUTHOR);
        final TheoryException forbidden = new TheoryException(TheoryErrorCode.FORBIDDEN, CourseBankGuard.REJECTION);
        doThrow(forbidden).when(guard).requireItemWriter(eq(ORG), eq(COURSE), eq(COLLEAGUE), any());

        assertThatThrownBy(() -> access.writable(ORG, 1L, COLLEAGUE)).isSameAs(forbidden);
    }

    @Test
    @DisplayName("BAN-07 - quien no es docente del curso recibe el 404 de categoria inexistente")
    void nonTeacherGetsTheHiddenNotFound() {
        stored(1L, COURSE, AUTHOR);
        doThrowHidden();

        assertThatThrownBy(() -> access.writable(ORG, 1L, COLLEAGUE))
                .isInstanceOf(OwnershipDeniedException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("BAN-07 - una categoria personal anterior da 404 aun para su autor y no consulta a Cursos")
    void legacyPersonalCategoryIsNotWritable() {
        stored(2L, null, AUTHOR);

        assertThatThrownBy(() -> access.writable(ORG, 2L, AUTHOR))
                .isExactlyInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("no existe la categoria 2");
        assertThatThrownBy(() -> access.writable(ORG, 2L, COLLEAGUE)).isInstanceOf(OwnershipDeniedException.class);
        verifyNoInteractions(guard);
    }

    @Test
    @DisplayName("HU110 - una categoria inexistente da el 404 comun, no el de categoria ajena")
    void missingCategoryIsPlainNotFound() {
        when(categories.findByIdAndOrganizationIdAndDeletedAtIsNull(9L, ORG)).thenReturn(Optional.empty());
        when(categories.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> access.writable(ORG, 9L, AUTHOR))
                .isExactlyInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("no existe la categoria 9");
    }

    @Test
    @DisplayName("BAN-07 - se filtra por la categoria del curso que se lista y no por la de otro curso")
    void visibleOnlyInItsCourse() {
        stored(1L, COURSE, AUTHOR);

        assertThatCode(() -> access.requireVisible(ORG, 1L, COLLEAGUE, COURSE)).doesNotThrowAnyException();
        assertThatThrownBy(() -> access.requireVisible(ORG, 1L, COLLEAGUE, OTHER_COURSE))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> access.requireVisible(ORG, 1L, AUTHOR, null))
                .as("sin curso solo sirven las personales, aunque la haya creado el")
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @DisplayName("BAN-07 - una categoria personal anterior no sirve para filtrar el curso, ni a su autor")
    void legacyPersonalIsNotVisible() {
        stored(2L, null, AUTHOR);

        assertThatThrownBy(() -> access.requireVisible(ORG, 2L, AUTHOR, COURSE)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> access.requireVisible(ORG, 2L, COLLEAGUE, COURSE))
                .isInstanceOf(OwnershipDeniedException.class);
    }

    @Test
    @DisplayName("HU110 Escenario 5 - sin categorias pedidas no consulta la base")
    void emptyRequestDoesNotQuery() {
        access.requireAllUsable(ORG, Set.of(), COURSE, AUTHOR);

        verify(categories, never()).findAllByIdInAndOrganizationIdAndDeletedAtIsNull(anyCollection(), any());
    }

    @Test
    @DisplayName("BAN-07 Escenario 5 - informa la menor categoria que no se puede usar en la pregunta del curso")
    void reportsTheSmallestUnusableCategory() {
        final ItemCategoryEntity mine = entity(3L, COURSE, COLLEAGUE);
        final ItemCategoryEntity legacy = entity(4L, null, AUTHOR);
        final ItemCategoryEntity otherCourse = entity(5L, OTHER_COURSE, AUTHOR);
        when(categories.findAllByIdInAndOrganizationIdAndDeletedAtIsNull(anyCollection(), eq(ORG)))
                .thenReturn(List.of(mine, legacy, otherCourse));
        when(categories.findById(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> access.requireAllUsable(ORG, Set.of(3L, 4L, 5L, 8L), COURSE, AUTHOR))
                .as("la personal anterior del autor tampoco se puede usar")
                .hasMessageContaining("no existe la categoria 4");
        assertThatCode(() -> access.requireAllUsable(ORG, Set.of(3L), COURSE, AUTHOR)).doesNotThrowAnyException();
    }

    @SuppressWarnings("unchecked")
    private void doThrowHidden() {
        doAnswer(invocation -> {
            throw ((Supplier<? extends RuntimeException>) invocation.getArgument(3)).get();
        }).when(guard).requireItemWriter(eq(ORG), eq(COURSE), eq(COLLEAGUE), any());
    }

    private ItemCategoryEntity stored(final Long id, final UUID cohortId, final String author) {
        final ItemCategoryEntity category = entity(id, cohortId, author);
        when(categories.findByIdAndOrganizationIdAndDeletedAtIsNull(id, ORG)).thenReturn(Optional.of(category));
        when(categories.findById(id)).thenReturn(Optional.of(category));
        return category;
    }

    private static ItemCategoryEntity entity(final Long id, final UUID cohortId, final String author) {
        final ItemCategoryEntity category = new ItemCategoryEntity(ORG, cohortId, author, "cat-" + id,
                Instant.parse("2026-11-04T12:00:00Z"));
        category.setId(id);
        return category;
    }
}
