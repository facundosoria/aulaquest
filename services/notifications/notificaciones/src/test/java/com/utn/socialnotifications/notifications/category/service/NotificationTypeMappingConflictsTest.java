package com.utn.socialnotifications.notifications.category.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryRepository;
import com.utn.socialnotifications.notifications.category.repository.NotificationTypeCategoryRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

/** Two admins changing the same mapping at once: the loser is told, nothing is half-saved. */
class NotificationTypeMappingConflictsTest {

    private final NotificationCategoryRepository categories = mock(NotificationCategoryRepository.class);
    private final NotificationTypeCategoryRepository mappings = mock(NotificationTypeCategoryRepository.class);
    private final CategoryAuditRecorder audit = mock(CategoryAuditRecorder.class);
    private final NotificationTypeMappingService service = new NotificationTypeMappingService(categories, mappings,
            audit, mock(CategoryCatalogLoader.class), Runnable::run);

    @Test
    void listsTheMappingsAndTheTypesWithoutOne() {
        final NotificationTypeCategory mapping = new NotificationTypeCategory("CHAT_X", "CHAT", "admin",
                Instant.parse("2026-10-30T12:00:00Z"));
        when(mappings.findAllByOrderByNotificationTypeAsc()).thenReturn(List.of(mapping));
        when(mappings.findUnmappedTypes()).thenReturn(List.of("NEW_EVENT"));

        assertThat(service.list()).containsExactly(mapping);
        assertThat(service.unmappedTypes()).containsExactly("NEW_EVENT");
    }

    @Test
    void aCreateThatRacesAnotherIsAConflict() {
        when(categories.existsById("SYSTEM")).thenReturn(true);
        when(mappings.findById("NEW_EVENT")).thenReturn(Optional.empty());
        when(mappings.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));

        assertThrows(ApiException.class, () -> service.assign("NEW_EVENT", "SYSTEM", "admin", "motivo"));
        verify(audit, never()).recordMapping(any(), any(), any(), any());
    }

    @Test
    void aMoveThatRacesAnotherIsAConflict() {
        when(categories.existsById("SYSTEM")).thenReturn(true);
        when(mappings.findById("CHAT_X")).thenReturn(Optional.of(new NotificationTypeCategory("CHAT_X", "CHAT",
                "admin", Instant.parse("2026-10-30T12:00:00Z"))));
        when(mappings.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("stale"));

        assertThrows(ApiException.class, () -> service.assign("CHAT_X", "SYSTEM", "admin", "motivo"));
    }

    @Test
    void aRemovalThatRacesAnotherIsAConflict() {
        when(mappings.findById("CHAT_X")).thenReturn(Optional.of(new NotificationTypeCategory("CHAT_X", "CHAT",
                "admin", Instant.parse("2026-10-30T12:00:00Z"))));
        doThrow(new OptimisticLockingFailureException("stale")).when(mappings).flush();

        assertThrows(ApiException.class, () -> service.unassign("CHAT_X", "admin", "motivo"));
    }

    @Test
    void everyChangeNeedsAReason() {
        assertThrows(ApiException.class, () -> service.unassign("CHAT_X", "admin", " "));
        assertThrows(ApiException.class, () -> service.assign("CHAT_X", "CHAT", "admin", null));
    }
}
