package com.utn.socialnotifications.notifications.triggercatalog.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.ErrorTypes;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.notifications.triggercatalog.repository.TriggerCatalogRepository;
import com.utn.socialnotifications.notifications.triggercatalog.sync.CacheSynchronizer;
import com.utn.socialnotifications.notifications.triggercatalog.template.TemplateReferenceStatus;
import com.utn.socialnotifications.notifications.triggercatalog.template.TemplateReferenceValidator;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@ExtendWith(MockitoExtension.class)
class TriggerCatalogServiceTest {

    private static final String ADMIN_ID = "admin-1";
    private static final String REASON = "Trigger approved by admin";
    private static final Instant CREATED_AT = Instant.parse("2026-09-01T10:00:00Z");

    @Mock
    private TriggerCatalogRepository repository;

    @Mock
    private TriggerAuditService auditService;

    @Mock
    private TemplateReferenceValidator templateValidator;

    @Mock
    private TriggerCatalogCache cache;

    @Mock
    private CacheSynchronizer cacheSynchronizer;

    private TriggerCatalogService service;

    @BeforeEach
    void setUp() {
        service = new TriggerCatalogService(
                repository, auditService, templateValidator, cache, cacheSynchronizer);
    }

    private TriggerCatalog newCatalog(final String triggerId, final String templateId,
                                      final TriggerStatus status) {
        return new TriggerCatalog(
                UUID.randomUUID(),
                triggerId,
                "Nuevo desafio publicado",
                templateId,
                status,
                TriggerChannel.IN_APP,
                ADMIN_ID,
                CREATED_AT,
                CREATED_AT
        );
    }

    private TriggerCatalog newMandatoryCatalog(final String triggerId, final String templateId,
                                               final TriggerStatus status) {
        return new TriggerCatalog(
                UUID.randomUUID(),
                triggerId,
                "Trigger obligatorio",
                templateId,
                status,
                TriggerChannel.IN_APP,
                ADMIN_ID,
                CREATED_AT,
                CREATED_AT,
                true
        );
    }

    private TriggerCatalog newCatalogCreatedAt(final String triggerId, final Instant createdAt) {
        return new TriggerCatalog(
                UUID.randomUUID(),
                triggerId,
                "Nuevo desafio publicado",
                "TPL_APROBADA",
                TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP,
                ADMIN_ID,
                createdAt,
                createdAt
        );
    }

    @Test
    void createSavesCatalogAppendsAuditAndSchedulesCacheRefresh() {
        when(repository.existsByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(false);
        when(templateValidator.check("TPL_APROBADA")).thenReturn(TemplateReferenceStatus.AVAILABLE);

        TriggerCatalogCacheEntry created = service.create(
                "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_APROBADA", ADMIN_ID, REASON);

        ArgumentCaptor<TriggerCatalog> savedCaptor = ArgumentCaptor.forClass(TriggerCatalog.class);
        verify(repository).saveAndFlush(savedCaptor.capture());
        TriggerCatalog saved = savedCaptor.getValue();
        assertEquals("NUEVO_DESAFIO_PUBLICADO", saved.getTriggerId());
        assertEquals("Nuevo desafio publicado", saved.getTriggerName());
        assertEquals("TPL_APROBADA", saved.getTemplateId());
        assertEquals(TriggerStatus.ACTIVO, saved.getStatus());
        assertEquals(TriggerChannel.IN_APP, saved.getChannel());
        assertEquals(ADMIN_ID, saved.getUpdatedByAdminId());
        assertEquals(saved.getCreatedAt(), saved.getUpdatedAt());

        verify(auditService).recordCreate(saved, ADMIN_ID, REASON);

        ArgumentCaptor<Runnable> refreshTask = ArgumentCaptor.forClass(Runnable.class);
        verify(cacheSynchronizer).afterCommit(refreshTask.capture());
        when(repository.findAll()).thenReturn(List.of(saved));
        refreshTask.getValue().run();
        ArgumentCaptor<List<TriggerCatalogCacheEntry>> refreshedCaptor = ArgumentCaptor.forClass(List.class);
        verify(cache).refresh(refreshedCaptor.capture());
        assertEquals(List.of("NUEVO_DESAFIO_PUBLICADO"),
                refreshedCaptor.getValue().stream().map(TriggerCatalogCacheEntry::triggerId).toList());

        assertEquals(saved.getTriggerId(), created.triggerId());
        assertEquals(saved.getTemplateId(), created.templateId());
        assertEquals(saved.getStatus(), created.status());
        assertEquals(saved.getChannel(), created.channel());
        assertEquals(saved.getUpdatedAt(), created.updatedAt());
    }

    @Test
    void createRejectsDuplicateTriggerId() {
        when(repository.existsByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(true);

        ApiException error = assertThrows(ApiException.class,
                () -> service.create(
                        "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_APROBADA", ADMIN_ID, REASON));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals(ErrorTypes.TRIGGER_ALREADY_EXISTS, error.getType());
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
    }

    @Test
    void createRejectsMissingTemplateWithItsReason() {
        when(repository.existsByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(false);
        when(templateValidator.check("TPL_DESCONOCIDA")).thenReturn(TemplateReferenceStatus.NOT_FOUND);

        ApiException error = assertThrows(ApiException.class,
                () -> service.create(
                        "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_DESCONOCIDA", ADMIN_ID, REASON));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, error.getStatus());
        assertEquals(ErrorTypes.INVALID_TEMPLATE_REFERENCE, error.getType());
        assertEquals("TPL_DESCONOCIDA", error.getParams().get("templateId"));
        assertEquals("NOT_FOUND", error.getParams().get("reason"));
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
    }

    @Test
    void createRejectsDraftOnlyTemplateAsNotApproved() {
        when(repository.existsByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(false);
        when(templateValidator.check("TPL_BORRADOR")).thenReturn(TemplateReferenceStatus.NOT_APPROVED);

        ApiException error = assertThrows(ApiException.class,
                () -> service.create(
                        "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_BORRADOR", ADMIN_ID, REASON));

        assertEquals("NOT_APPROVED", error.getParams().get("reason"));
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
    }

    @Test
    void templateLookupFailureIsNotHiddenAsAnInvalidReference() {
        when(repository.existsByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(false);
        when(templateValidator.check("TPL_APROBADA"))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));

        assertThrows(org.springframework.dao.DataAccessResourceFailureException.class,
                () -> service.create(
                        "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_APROBADA", ADMIN_ID, REASON));
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
    }

    @Test
    void createTranslatesConcurrentDuplicateIntoConflict() {
        when(repository.existsByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(false);
        when(templateValidator.check("TPL_APROBADA")).thenReturn(TemplateReferenceStatus.AVAILABLE);
        when(repository.saveAndFlush(any(TriggerCatalog.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key: uk_notification_trigger_catalog"));

        ApiException error = assertThrows(ApiException.class,
                () -> service.create(
                        "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_APROBADA", ADMIN_ID, REASON));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals(ErrorTypes.TRIGGER_ALREADY_EXISTS, error.getType());
        verify(auditService, never()).recordCreate(any(), any(), any());
        verify(cacheSynchronizer, never()).afterCommit(any(Runnable.class));
    }

    @Test
    void updateRejectsUnknownTrigger() {
        when(repository.findByTriggerId("DESAFIO_DESCONOCIDO")).thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class,
                () -> service.update("DESAFIO_DESCONOCIDO", ADMIN_ID, REASON, "TPL_APROBADA", TriggerStatus.ACTIVO));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals(ErrorTypes.TRIGGER_NOT_FOUND, error.getType());
    }

    @Test
    void updateRejectsNoChange() {
        when(repository.findByTriggerId("NUEVO_DESAFIO_PUBLICADO"))
                .thenReturn(Optional.of(newCatalog("NUEVO_DESAFIO_PUBLICADO", "TPL_APROBADA", TriggerStatus.ACTIVO)));

        ApiException error = assertThrows(ApiException.class,
                () -> service.update("NUEVO_DESAFIO_PUBLICADO", ADMIN_ID, REASON, null, null));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals(ErrorTypes.VALIDATION, error.getType());
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
    }

    @Test
    void updateRejectsDeprecatedTemplateAsNotActive() {
        when(repository.findByTriggerId("NUEVO_DESAFIO_PUBLICADO"))
                .thenReturn(Optional.of(newCatalog("NUEVO_DESAFIO_PUBLICADO", "TPL_APROBADA", TriggerStatus.ACTIVO)));
        when(templateValidator.check("TPL_DESCONOCIDA")).thenReturn(TemplateReferenceStatus.NOT_ACTIVE);

        ApiException error = assertThrows(ApiException.class,
                () -> service.update("NUEVO_DESAFIO_PUBLICADO", ADMIN_ID, REASON, "TPL_DESCONOCIDA", null));

        assertEquals("NOT_ACTIVE", error.getParams().get("reason"));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, error.getStatus());
        assertEquals(ErrorTypes.INVALID_TEMPLATE_REFERENCE, error.getType());
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
    }

    @Test
    void updateRejectsResubmittingTheSameCurrentValues() {
        when(repository.findByTriggerId("NUEVO_DESAFIO_PUBLICADO"))
                .thenReturn(Optional.of(newCatalog("NUEVO_DESAFIO_PUBLICADO", "TPL_APROBADA", TriggerStatus.ACTIVO)));

        ApiException error = assertThrows(ApiException.class,
                () -> service.update(
                        "NUEVO_DESAFIO_PUBLICADO", ADMIN_ID, REASON, "TPL_APROBADA", TriggerStatus.ACTIVO));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals(ErrorTypes.VALIDATION, error.getType());
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
        verify(templateValidator, never()).check(any());
    }

    @Test
    void updateTranslatesConcurrentModificationIntoConflict() {
        TriggerCatalog previous = newCatalog("NUEVO_DESAFIO_PUBLICADO", "TPL_APROBADA", TriggerStatus.ACTIVO);
        when(repository.findByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(Optional.of(previous));
        when(templateValidator.check("TPL_NUEVA")).thenReturn(TemplateReferenceStatus.AVAILABLE);
        when(repository.saveAndFlush(any(TriggerCatalog.class)))
                .thenThrow(new ObjectOptimisticLockingFailureException(TriggerCatalog.class, previous.getId()));

        ApiException error = assertThrows(ApiException.class,
                () -> service.update("NUEVO_DESAFIO_PUBLICADO", ADMIN_ID, REASON, "TPL_NUEVA", null));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals(ErrorTypes.TRIGGER_CONCURRENTLY_MODIFIED, error.getType());
        verify(auditService, never()).recordUpdate(any(), any(), any(), any());
        verify(cacheSynchronizer, never()).afterCommit(any(Runnable.class));
    }

    @Test
    void updateAppliesChangesKeepsIdentityAndChannelAndRecordsAudit() {
        TriggerCatalog previous = newCatalog("NUEVO_DESAFIO_PUBLICADO", "TPL_APROBADA", TriggerStatus.ACTIVO);
        when(repository.findByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(Optional.of(previous));
        when(templateValidator.check("TPL_NUEVA")).thenReturn(TemplateReferenceStatus.AVAILABLE);

        TriggerCatalogCacheEntry updated = service.update(
                "NUEVO_DESAFIO_PUBLICADO", ADMIN_ID, REASON, "TPL_NUEVA", TriggerStatus.INACTIVO);

        ArgumentCaptor<TriggerCatalog> savedCaptor = ArgumentCaptor.forClass(TriggerCatalog.class);
        verify(repository).saveAndFlush(savedCaptor.capture());
        TriggerCatalog saved = savedCaptor.getValue();
        assertEquals(previous.getId(), saved.getId());
        assertEquals(previous.getTriggerName(), saved.getTriggerName());
        assertEquals(previous.getCreatedAt(), saved.getCreatedAt());
        assertEquals("TPL_NUEVA", saved.getTemplateId());
        assertEquals(TriggerStatus.INACTIVO, saved.getStatus());
        assertEquals(TriggerChannel.IN_APP, saved.getChannel());
        assertEquals(ADMIN_ID, saved.getUpdatedByAdminId());
        assertTrue(saved.getUpdatedAt().isAfter(previous.getUpdatedAt()));

        verify(auditService).recordUpdate(previous, saved, ADMIN_ID, REASON);
        verify(cacheSynchronizer).afterCommit(any(Runnable.class));

        assertEquals("TPL_NUEVA", updated.templateId());
        assertEquals(TriggerStatus.INACTIVO, updated.status());
        assertEquals(ADMIN_ID, updated.updatedByAdminId());
    }

    @Test
    void updateRejectsDeactivationOfSystemRequiredTrigger() {
        when(repository.findByTriggerId("VENCIMIENTO_CONSERVACION")).thenReturn(Optional.of(
                newMandatoryCatalog("VENCIMIENTO_CONSERVACION", "TPL_APROBADA", TriggerStatus.ACTIVO)));

        ApiException error = assertThrows(ApiException.class, () -> service.update(
                "VENCIMIENTO_CONSERVACION", ADMIN_ID, REASON, null, TriggerStatus.INACTIVO));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals(ErrorTypes.SYSTEM_TRIGGER_CANNOT_BE_DISABLED, error.getType());
        verify(repository, never()).saveAndFlush(any(TriggerCatalog.class));
        verify(auditService, never()).recordUpdate(any(), any(), any(), any());
        verify(cacheSynchronizer, never()).afterCommit(any(Runnable.class));
    }

    @Test
    void updateAllowsTemplateReassignmentForSystemRequiredTrigger() {
        TriggerCatalog previous = newMandatoryCatalog("VENCIMIENTO_CONSERVACION", "TPL_APROBADA", TriggerStatus.ACTIVO);
        when(repository.findByTriggerId("VENCIMIENTO_CONSERVACION")).thenReturn(Optional.of(previous));
        when(templateValidator.check("TPL_NUEVA")).thenReturn(TemplateReferenceStatus.AVAILABLE);

        TriggerCatalogCacheEntry updated = service.update(
                "VENCIMIENTO_CONSERVACION", ADMIN_ID, REASON, "TPL_NUEVA", null);

        ArgumentCaptor<TriggerCatalog> savedCaptor = ArgumentCaptor.forClass(TriggerCatalog.class);
        verify(repository).saveAndFlush(savedCaptor.capture());
        assertTrue(savedCaptor.getValue().isSystemRequired());
        assertEquals("TPL_NUEVA", savedCaptor.getValue().getTemplateId());
        assertEquals(TriggerStatus.ACTIVO, savedCaptor.getValue().getStatus());
        assertEquals("TPL_NUEVA", updated.templateId());
    }

    @Test
    void updateAllowsDeactivationOfNormalTrigger() {
        when(repository.findByTriggerId("NUEVO_DESAFIO_PUBLICADO")).thenReturn(Optional.of(
                newCatalog("NUEVO_DESAFIO_PUBLICADO", "TPL_APROBADA", TriggerStatus.ACTIVO)));

        TriggerCatalogCacheEntry updated = service.update(
                "NUEVO_DESAFIO_PUBLICADO", ADMIN_ID, REASON, null, TriggerStatus.INACTIVO);

        assertEquals(TriggerStatus.INACTIVO, updated.status());
    }

    @Test
    void listReturnsCacheEntriesWhenCacheIsWarm() {
        TriggerCatalogCacheEntry cached = new TriggerCatalogCacheEntry(
                "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_APROBADA",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, ADMIN_ID, CREATED_AT);
        when(cache.getEntries()).thenReturn(List.of(cached));

        List<TriggerCatalogCacheEntry> listed = service.list();

        assertEquals(List.of(cached), listed);
        verify(repository, never()).findAll();
        verify(cache, never()).refresh(anyList());
    }

    @Test
    void listRebuildsFromRepositoryInCreatedAtOrderWhenCacheIsEmpty() {
        when(cache.getEntries()).thenReturn(List.of());
        TriggerCatalog older = newCatalogCreatedAt("AAA_DESAFIO", Instant.parse("2026-09-01T08:00:00Z"));
        TriggerCatalog newer = newCatalogCreatedAt("BBB_DESAFIO", Instant.parse("2026-09-01T09:00:00Z"));
        when(repository.findAll()).thenReturn(List.of(newer, older));

        List<TriggerCatalogCacheEntry> listed = service.list();

        assertEquals(List.of("AAA_DESAFIO", "BBB_DESAFIO"),
                listed.stream().map(TriggerCatalogCacheEntry::triggerId).toList());

        ArgumentCaptor<List<TriggerCatalogCacheEntry>> refreshedCaptor = ArgumentCaptor.forClass(List.class);
        verify(cache).refresh(refreshedCaptor.capture());
        assertEquals(List.of("AAA_DESAFIO", "BBB_DESAFIO"),
                refreshedCaptor.getValue().stream().map(TriggerCatalogCacheEntry::triggerId).toList());
    }
}
