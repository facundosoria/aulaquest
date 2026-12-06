package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryLinkRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU110 - Solo el indice unico de nombre se traduce a "nombre repetido": otra restriccion de la base
 * sale como lo que es, en vez de esconderse detras de un mensaje equivocado.
 */
class ItemCategoryServiceImplTest {

    private static final String TEACHER = "teacher-110-unit";

    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000007");

    private final ItemCategoryRepository categories = mock(ItemCategoryRepository.class);
    private final CourseBankGuard guard = mock(CourseBankGuard.class);
    private ItemCategoryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ItemCategoryServiceImpl(categories, mock(ItemCategoryLinkRepository.class),
                mock(ItemRepository.class), Clock.fixed(Instant.parse("2026-10-20T12:00:00Z"), ZoneOffset.UTC),
                guard, mock(BankItemAccess.class), new ItemCategoryAccess(categories, guard));
    }

    @Test
    @DisplayName("HU110 Escenario 4 - la violacion del indice de nombre del curso (dos altas a la vez) es el 409 de "
            + "nombre repetido")
    void nameIndexViolationIsNameTaken() {
        when(categories.saveAndFlush(any(ItemCategoryEntity.class)))
                .thenThrow(violationOf(ItemCategoryServiceImpl.COURSE_NAME_INDEX));

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_CATEGORY_NAME_TAKEN));
    }

    @Test
    @DisplayName("HU110 - otra restriccion de la base no se disfraza de nombre repetido")
    void otherViolationIsRethrown() {
        final DataIntegrityViolationException other = violationOf("ck_item_categories_name_not_blank");
        when(categories.saveAndFlush(any(ItemCategoryEntity.class))).thenThrow(other);

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null)).isSameAs(other);
    }

    @Test
    @DisplayName("BAN-07 - con curso, quien no es docente recibe el 403 y no se lee ninguna categoria")
    void listOfCourseRequiresATeacher() {
        final TheoryException forbidden = new TheoryException(TheoryErrorCode.FORBIDDEN, CourseBankGuard.REJECTION);
        doThrow(forbidden).when(guard).requireReader(TestOrganizations.PRIMARY, COURSE, TEACHER);

        assertThatThrownBy(() -> service.list(TestOrganizations.PRIMARY, TEACHER, COURSE)).isSameAs(forbidden);
        verifyNoInteractions(categories);
    }

    @Test
    @DisplayName("BAN-07 - con curso se listan las del curso, de todos sus docentes")
    void listOfCourseReadsTheCourse() {
        service.list(TestOrganizations.PRIMARY, TEACHER, COURSE);

        verify(categories).listCourseWithItemCount(TestOrganizations.PRIMARY, COURSE);
    }

    @Test
    @DisplayName("BAN-07 - crear en el curso exige escribir en el antes de contar o guardar")
    void createInCourseRequiresAWriter() {
        final TheoryException forbidden = new TheoryException(TheoryErrorCode.FORBIDDEN, CourseBankGuard.REJECTION);
        doThrow(forbidden).when(guard).requireWriter(TestOrganizations.PRIMARY, COURSE, TEACHER);

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null))
                .isSameAs(forbidden);
        verifyNoInteractions(categories);
    }

    @Test
    @DisplayName("BAN-07 - el limite se cuenta por curso: 100 categorias del curso frenan el alta")
    void courseLimitIsPerCourse() {
        when(categories.countByOrganizationIdAndCourseCohortIdAndParentIdIsNullAndDeletedAtIsNull(
                TestOrganizations.PRIMARY, COURSE))
                .thenReturn((long) ItemCategoryServiceImpl.MAX_CATEGORIES_PER_COURSE);

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED));
        verify(categories, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("BAN-07 - la categoria nueva queda del curso, con quien la creo como autor")
    void createSavesTheCourse() {
        when(categories.saveAndFlush(any(ItemCategoryEntity.class))).thenAnswer(invocation -> {
            final ItemCategoryEntity saved = invocation.getArgument(0);
            saved.setId(40L);
            return saved;
        });

        assertThat(service.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null).id()).isEqualTo(40L);
        final ArgumentCaptor<ItemCategoryEntity> saved = ArgumentCaptor.forClass(ItemCategoryEntity.class);
        verify(categories).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getCourseCohortId()).isEqualTo(COURSE);
        assertThat(saved.getValue().getAuthorId()).isEqualTo(TEACHER);
    }

    @Test
    @DisplayName("BAN-07 - el nombre tomado en el curso es el 409 de nombre repetido")
    void courseNameTakenIsRejected() {
        when(categories.nameTakenInCourse(TestOrganizations.PRIMARY, COURSE, null, "Signals")).thenReturn(true);

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_CATEGORY_NAME_TAKEN));
        verify(categories, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("BAN-07 - renombrar una categoria del curso compara con las del curso, no con las del profesor")
    void renameOfCourseCategoryChecksTheCourse() {
        final ItemCategoryEntity category = new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, "other-teacher",
                "Old", Instant.parse("2026-10-20T12:00:00Z"));
        category.setId(41L);
        when(categories.findByIdAndOrganizationIdAndDeletedAtIsNull(41L, TestOrganizations.PRIMARY))
                .thenReturn(Optional.of(category));
        when(categories.nameTakenInCourseByOther(TestOrganizations.PRIMARY, COURSE, null, "New", 41L)).thenReturn(true);

        assertThatThrownBy(() -> service.rename(TestOrganizations.PRIMARY, 41L, "New", TEACHER))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_CATEGORY_NAME_TAKEN));
        assertThat(category.getName()).isEqualTo("Old");
    }

    @Test
    @DisplayName("BAN-07 - una subcategoria queda con su padre y su nombre se compara solo con sus hermanas")
    void subcategoryKeepsItsParent() {
        parent(50L, COURSE, null);
        when(categories.saveAndFlush(any(ItemCategoryEntity.class))).thenAnswer(invocation -> {
            final ItemCategoryEntity saved = invocation.getArgument(0);
            saved.setId(51L);
            return saved;
        });

        assertThat(service.create(TestOrganizations.PRIMARY, "Teoria", TEACHER, COURSE, 50L).parentId()).isEqualTo(50L);
        final ArgumentCaptor<ItemCategoryEntity> saved = ArgumentCaptor.forClass(ItemCategoryEntity.class);
        verify(categories).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getParentId()).isEqualTo(50L);
        verify(categories).nameTakenInCourse(TestOrganizations.PRIMARY, COURSE, 50L, "Teoria");
        verify(categories, never())
                .countByOrganizationIdAndCourseCohortIdAndParentIdIsNullAndDeletedAtIsNull(any(), any());
    }

    @Test
    @DisplayName("BAN-07 - 20 subcategorias frenan el alta de otra en esa categoria")
    void subcategoryLimitIsPerParent() {
        parent(50L, COURSE, null);
        when(categories.countByParentIdAndDeletedAtIsNull(50L))
                .thenReturn((long) ItemCategoryServiceImpl.MAX_SUBCATEGORIES_PER_CATEGORY);

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Teoria", TEACHER, COURSE, 50L))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED);
                    assertThat(ex.params()).containsEntry("max", ItemCategoryServiceImpl.MAX_SUBCATEGORIES_PER_CATEGORY);
                });
        verify(categories, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("BAN-07 - una subcategoria no tiene hijas: un solo nivel")
    void subcategoryOfASubcategoryIsTooDeep() {
        parent(52L, COURSE, 50L);

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Hoja", TEACHER, COURSE, 52L))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_CATEGORY_TOO_DEEP));
        verify(categories, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("BAN-07 - un padre de otro curso o inexistente da 404 y no crea nada")
    void parentOfAnotherCourseIsNotFound() {
        parent(53L, UUID.fromString("00000000-0000-0000-0000-000000000008"), null);
        when(categories.findById(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Teoria", TEACHER, COURSE, 53L))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("no existe la categoria 53");
        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Teoria", TEACHER, COURSE, 99L))
                .isInstanceOf(ResponseStatusException.class);
        verify(categories, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("BAN-07 - la violacion del indice de nombre entre hermanas tambien es el 409 de nombre repetido")
    void parentNameIndexViolationIsNameTaken() {
        parent(50L, COURSE, null);
        when(categories.saveAndFlush(any(ItemCategoryEntity.class)))
                .thenThrow(violationOf(ItemCategoryServiceImpl.PARENT_NAME_INDEX));

        assertThatThrownBy(() -> service.create(TestOrganizations.PRIMARY, "Teoria", TEACHER, COURSE, 50L))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_CATEGORY_NAME_TAKEN));
    }

    private void parent(final Long id, final UUID cohortId, final Long grandParentId) {
        final ItemCategoryEntity parent = new ItemCategoryEntity(TestOrganizations.PRIMARY, cohortId, "other-teacher",
                "Padre " + id, Instant.parse("2026-10-20T12:00:00Z"));
        parent.setId(id);
        parent.setParentId(grandParentId);
        when(categories.findByIdAndOrganizationIdAndDeletedAtIsNull(id, TestOrganizations.PRIMARY))
                .thenReturn(Optional.of(parent));
    }

    private static DataIntegrityViolationException violationOf(final String constraint) {
        return new DataIntegrityViolationException("violacion",
                new ConstraintViolationException("violacion", new SQLException("23505"), constraint));
    }
}
