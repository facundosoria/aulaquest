package com.utn.socialnotifications.notifications.category.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.model.NotificationCategoryAudit;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryRepository;
import com.utn.socialnotifications.notifications.category.repository.NotificationTypeCategoryRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class NotificationTypeMappingServiceTest {

    private final NotificationCategoryRepository categories = mock(NotificationCategoryRepository.class);
    private final NotificationTypeCategoryRepository mappings = mock(NotificationTypeCategoryRepository.class);
    private final CategoryAuditRecorder audit = mock(CategoryAuditRecorder.class);
    private final CategoryCatalogLoader loader = mock(CategoryCatalogLoader.class);
    private final NotificationTypeMappingService service = new NotificationTypeMappingService(categories, mappings,
            audit, loader, Runnable::run);

    @Test
    void assignsAnUnmappedType() {
        when(categories.existsById("SYSTEM")).thenReturn(true);
        when(mappings.findById("NEW_EVENT")).thenReturn(Optional.empty());

        NotificationTypeCategory stored = service.assign("NEW_EVENT", "SYSTEM", "admin", "motivo");

        assertEquals("SYSTEM", stored.getCategoryCode());
        verify(mappings).saveAndFlush(any(NotificationTypeCategory.class));
        verify(audit).recordMapping(eq(NotificationCategoryAudit.ACTION_CREATE), any(), eq("admin"), eq("motivo"));
        verify(loader).reload();
    }

    @Test
    void movesAMappedType() {
        NotificationTypeCategory existing = new NotificationTypeCategory("EXPORT_READY", "SYSTEM", "system",
                Instant.EPOCH);
        when(categories.existsById("COURSES")).thenReturn(true);
        when(mappings.findById("EXPORT_READY")).thenReturn(Optional.of(existing));

        NotificationTypeCategory stored = service.assign("EXPORT_READY", "COURSES", "admin", "motivo");

        assertEquals("COURSES", stored.getCategoryCode());
        verify(audit).recordMapping(eq(NotificationCategoryAudit.ACTION_UPDATE), any(), eq("admin"), eq("motivo"));
    }

    @Test
    void assigningTheSameCategoryChangesNothing() {
        NotificationTypeCategory existing = new NotificationTypeCategory("EXPORT_READY", "SYSTEM", "system",
                Instant.EPOCH);
        when(categories.existsById("SYSTEM")).thenReturn(true);
        when(mappings.findById("EXPORT_READY")).thenReturn(Optional.of(existing));

        service.assign("EXPORT_READY", "SYSTEM", "admin", "motivo");

        verify(audit, never()).recordMapping(any(), any(), any(), any());
        verify(loader, never()).reload();
    }

    @Test
    void rejectsAnUnknownCategory() {
        when(categories.existsById("NOPE")).thenReturn(false);

        ApiException error = assertThrows(ApiException.class,
                () -> service.assign("EXPORT_READY", "NOPE", "admin", "motivo"));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
    }

    @Test
    void rejectsAMalformedType() {
        ApiException error = assertThrows(ApiException.class,
                () -> service.assign("export-ready", "SYSTEM", "admin", "motivo"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void unassignsAndAuditsTheRemoval() {
        NotificationTypeCategory existing = new NotificationTypeCategory("EXPORT_READY", "SYSTEM", "system",
                Instant.EPOCH);
        when(mappings.findById("EXPORT_READY")).thenReturn(Optional.of(existing));

        service.unassign("EXPORT_READY", "admin", "motivo");

        verify(mappings).delete(existing);
        verify(audit).recordMapping(eq(NotificationCategoryAudit.ACTION_DELETE), any(), eq("admin"), eq("motivo"));
    }

    @Test
    void unassigningAnUnmappedTypeIsNotFound() {
        when(mappings.findById("EXPORT_READY")).thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class,
                () -> service.unassign("EXPORT_READY", "admin", "motivo"));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
    }
}
