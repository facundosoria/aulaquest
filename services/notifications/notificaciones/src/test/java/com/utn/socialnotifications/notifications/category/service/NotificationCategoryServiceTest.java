package com.utn.socialnotifications.notifications.category.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import com.utn.socialnotifications.notifications.category.model.NotificationCategory;
import com.utn.socialnotifications.notifications.category.model.NotificationCategoryAudit;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryRepository;
import com.utn.socialnotifications.notifications.category.repository.NotificationTypeCategoryRepository;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.CategoryEdit;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.NewCategory;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class NotificationCategoryServiceTest {

    private final NotificationCategoryRepository categories = mock(NotificationCategoryRepository.class);
    private final NotificationTypeCategoryRepository mappings = mock(NotificationTypeCategoryRepository.class);
    private final CategoryAuditRecorder audit = mock(CategoryAuditRecorder.class);
    private final CategoryCatalogLoader loader = mock(CategoryCatalogLoader.class);
    private final NotificationCategoryService service = new NotificationCategoryService(categories, mappings, audit,
            new NotificationCategoryCatalog(), loader, Runnable::run);

    @Test
    void createsAnActiveCategoryAndAuditsIt() {
        CategoryView created = service.create(new NewCategory("EXAMS", "Exámenes", 70), "admin", "Pedido del PO");

        assertEquals("EXAMS", created.code());
        assertEquals(true, created.active());
        verify(categories).saveAndFlush(any(NotificationCategory.class));
        verify(audit).recordCategory(eq(NotificationCategoryAudit.ACTION_CREATE), any(), eq("admin"),
                eq("Pedido del PO"));
        verify(loader).reload();
    }

    @Test
    void rejectsAMalformedCode() {
        ApiException error = assertThrows(ApiException.class,
                () -> service.create(new NewCategory("exams", "Exámenes", 70), "admin", "motivo"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void rejectsADuplicatedCode() {
        when(categories.existsById("CHAT")).thenReturn(true);

        ApiException error = assertThrows(ApiException.class,
                () -> service.create(new NewCategory("CHAT", "Mensajes", 30), "admin", "motivo"));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
    }

    @Test
    void requiresAReason() {
        ApiException error = assertThrows(ApiException.class,
                () -> service.create(new NewCategory("EXAMS", "Exámenes", 70), "admin", " "));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        verify(categories, never()).saveAndFlush(any());
    }

    @Test
    void cannotDisableTheSystemCategory() throws ReflectiveOperationException {
        when(categories.findById(CategorySpecs.OTHER)).thenReturn(Optional.of(systemCategory()));

        ApiException error = assertThrows(ApiException.class,
                () -> service.update(CategorySpecs.OTHER, new CategoryEdit(null, null, false), "admin", "motivo"));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
    }

    @Test
    void canRenameTheSystemCategory() throws ReflectiveOperationException {
        when(categories.findById(CategorySpecs.OTHER)).thenReturn(Optional.of(systemCategory()));

        CategoryView updated = service.update(CategorySpecs.OTHER, new CategoryEdit("Varios", null, null),
                "admin", "motivo");

        assertEquals("Varios", updated.defaultLabel());
    }

    @Test
    void rejectsAnUpdateThatChangesNothing() {
        when(categories.findById("CHAT")).thenReturn(Optional.of(category("CHAT")));

        ApiException error = assertThrows(ApiException.class,
                () -> service.update("CHAT", new CategoryEdit("CHAT", null, true), "admin", "motivo"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void updatingAnUnknownCategoryIsNotFound() {
        when(categories.findById("NOPE")).thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class,
                () -> service.update("NOPE", new CategoryEdit("x", null, null), "admin", "motivo"));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
    }

    @Test
    void deletingReleasesTheTypesAndAuditsEachOne() {
        NotificationCategory chat = category("CHAT");
        List<NotificationTypeCategory> released = List.of(
                new NotificationTypeCategory("CHAT_MESSAGE_SENT", "CHAT", "system", Instant.EPOCH),
                new NotificationTypeCategory("APPEAL_RESOLUTION", "CHAT", "system", Instant.EPOCH));
        when(categories.findById("CHAT")).thenReturn(Optional.of(chat));
        when(mappings.findByCategoryCode("CHAT")).thenReturn(released);

        service.delete("CHAT", "admin", "motivo");

        verify(mappings).deleteAll(released);
        verify(audit, times(2)).recordMapping(eq(NotificationCategoryAudit.ACTION_DELETE), any(), eq("admin"),
                anyString());
        verify(audit).recordCategory(eq(NotificationCategoryAudit.ACTION_DELETE), any(), eq("admin"), anyString());
        verify(categories).delete(chat);
        verify(loader).reload();
    }

    @Test
    void cannotDeleteTheSystemCategory() throws ReflectiveOperationException {
        when(categories.findById(CategorySpecs.OTHER)).thenReturn(Optional.of(systemCategory()));

        ApiException error = assertThrows(ApiException.class,
                () -> service.delete(CategorySpecs.OTHER, "admin", "motivo"));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        verify(categories, never()).delete(any());
    }

    private static NotificationCategory category(final String code) {
        return new NotificationCategory(code, code, 10, "system", Instant.EPOCH);
    }

    private static NotificationCategory systemCategory() throws ReflectiveOperationException {
        NotificationCategory other = category(CategorySpecs.OTHER);
        Field flag = NotificationCategory.class.getDeclaredField("systemDefined");
        flag.setAccessible(true);
        flag.setBoolean(other, true);
        return other;
    }
}
