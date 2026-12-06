package com.utn.socialnotifications.notifications.category.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.category.model.NotificationCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryRepository;
import com.utn.socialnotifications.notifications.category.repository.NotificationTypeCategoryRepository;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.CategoryEdit;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.NewCategory;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

/** Concurrent edits of a category, and a list that loads the catalog when it is still empty. */
class NotificationCategoryConflictsTest {

    private final NotificationCategoryRepository categories = mock(NotificationCategoryRepository.class);
    private final NotificationTypeCategoryRepository mappings = mock(NotificationTypeCategoryRepository.class);
    private final CategoryCatalogLoader loader = mock(CategoryCatalogLoader.class);
    private final NotificationCategoryService service = new NotificationCategoryService(categories, mappings,
            mock(CategoryAuditRecorder.class), new NotificationCategoryCatalog(), loader, Runnable::run);

    @Test
    void anEmptyCatalogIsLoadedBeforeListing() {
        when(loader.reload()).thenReturn(CategoryCatalogSnapshot.empty());

        assertThat(service.list()).isEmpty();
    }

    @Test
    void aCreateThatRacesAnotherIsAlreadyThere() {
        when(categories.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));

        assertThrows(ApiException.class,
                () -> service.create(new NewCategory("EXAMS", "Exámenes", 70), "admin", "motivo"));
    }

    @Test
    void anUpdateThatRacesAnotherIsAConflict() {
        when(categories.findById("EXAMS")).thenReturn(Optional.of(category()));
        when(categories.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("stale"));

        assertThrows(ApiException.class,
                () -> service.update("EXAMS", new CategoryEdit("Parciales", null, null), "admin", "motivo"));
    }

    @Test
    void aDeleteThatRacesAnotherIsAConflict() {
        when(categories.findById("EXAMS")).thenReturn(Optional.of(category()));
        when(mappings.findByCategoryCode("EXAMS")).thenReturn(List.of());
        doThrow(new OptimisticLockingFailureException("stale")).when(categories).flush();

        assertThrows(ApiException.class, () -> service.delete("EXAMS", "admin", "motivo"));
    }

    private static NotificationCategory category() {
        return new NotificationCategory("EXAMS", "Exámenes", 70, "admin", Instant.parse("2026-10-30T12:00:00Z"));
    }
}
