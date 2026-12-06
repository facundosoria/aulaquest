package com.utn.socialnotifications.notifications.triggercatalog.service;

import com.utn.socialnotifications.common.web.ApiException;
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
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Application service for the admin-managed notification trigger catalog.
 *
 * <p>Create and update run inside a transaction: uniqueness pre-check, fail-closed
 * template validation, the mandatory same-transaction audit write and the after-commit
 * cache refresh. Listing is cache-first, rebuilding from the database when the cache
 * is empty.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TriggerCatalogService {

    /** Catalog persistence. */
    private final TriggerCatalogRepository repository;

    /** Same-transaction append-only audit writer. */
    private final TriggerAuditService auditService;

    /** Fail-closed notification template reference validation. */
    private final TemplateReferenceValidator templateValidator;

    /** Read cache feeding cache-first listings. */
    private final TriggerCatalogCache cache;

    /** Schedules cache refreshes after the transaction commits. */
    private final CacheSynchronizer cacheSynchronizer;

    /**
     * Creates the trigger catalog service.
     *
     * @param catalogRepository catalog persistence.
     * @param catalogAuditService same-transaction append-only audit writer.
     * @param templateReferenceValidator fail-closed template reference validation.
     * @param catalogCache read cache for cache-first listings.
     * @param transactionCacheSynchronizer after-commit cache refresh scheduling.
     */
    public TriggerCatalogService(final TriggerCatalogRepository catalogRepository,
                                 final TriggerAuditService catalogAuditService,
                                 final TemplateReferenceValidator templateReferenceValidator,
                                 final TriggerCatalogCache catalogCache,
                                 final CacheSynchronizer transactionCacheSynchronizer) {
        this.repository = catalogRepository;
        this.auditService = catalogAuditService;
        this.templateValidator = templateReferenceValidator;
        this.cache = catalogCache;
        this.cacheSynchronizer = transactionCacheSynchronizer;
    }

    /**
     * Registers a new trigger in the catalog.
     *
     * <p>The trigger id must be unique, the referenced template must be available and
     * the audit row is written in the same transaction as the catalog row, so a failed
     * mutation rolls both back together.
     *
     * @param triggerId unique trigger business key.
     * @param triggerName human-readable trigger name.
     * @param templateId referenced notification template.
     * @param adminId gateway subject id of the creating admin.
     * @param reason non-blank justification for the mutation.
     * @return the cache representation of the created entry.
     * @throws ApiException 409 when the trigger id is already registered; 422 when the
     *         template reference is not available.
     */
    @Transactional
    public TriggerCatalogCacheEntry create(final String triggerId,
                                           final String triggerName,
                                           final String templateId,
                                           final String adminId,
                                           final String reason) {
        if (repository.existsByTriggerId(triggerId)) {
            throw ApiException.triggerAlreadyExists(triggerId);
        }
        requireUsableTemplate(templateId);
        Instant now = Instant.now();
        TriggerCatalog created = new TriggerCatalog(
                UUID.randomUUID(), triggerId, triggerName, templateId,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, adminId, now, now);
        try {
            repository.saveAndFlush(created);
        } catch (DataIntegrityViolationException exception) {
            throw ApiException.triggerAlreadyExists(triggerId, exception);
        }
        auditService.recordCreate(created, adminId, reason);
        cacheSynchronizer.afterCommit(() -> cache.refresh(loadAll()));
        return toEntry(created);
    }

    /**
     * Lists the whole catalog, cache-first.
     *
     * <p>Entries held by the cache are returned without touching the database. When the
     * cache is empty the catalog is rebuilt from the database in creation order and the
     * cache is refreshed with the rebuilt entries.
     *
     * @return all catalog entries, ascending by creation time.
     */
    public List<TriggerCatalogCacheEntry> list() {
        List<TriggerCatalogCacheEntry> cached = cache.getEntries();
        if (!cached.isEmpty()) {
            return cached;
        }
        List<TriggerCatalogCacheEntry> rebuilt = loadAll();
        cache.refresh(rebuilt);
        return rebuilt;
    }

    /**
     * Updates the template reference and/or the status of an existing trigger.
     *
     * <p>Identity fields (identifier, trigger name, creation time) and the channel stay
     * unchanged. The audit row is written in the same transaction as the update.
     *
     * @param triggerId trigger business key of the entry to update.
     * @param adminId gateway subject id of the updating admin.
     * @param reason non-blank justification for the mutation.
     * @param newTemplateId new template reference, or null to keep the current one.
     * @param newStatus new operational status, or null to keep the current one.
     * @return the cache representation of the updated entry.
     * @throws ApiException 404 when the trigger is not registered; 400 when the update
     *         changes nothing; 422 when the new template reference is not available; 409
     *         when another admin modified the trigger concurrently.
     */
    @Transactional
    public TriggerCatalogCacheEntry update(final String triggerId,
                                           final String adminId,
                                           final String reason,
                                           final String newTemplateId,
                                           final TriggerStatus newStatus) {
        TriggerCatalog previous = repository.findByTriggerId(triggerId)
                .orElseThrow(() -> ApiException.triggerNotFound(triggerId));
        boolean templateChanged = newTemplateId != null && !newTemplateId.equals(previous.getTemplateId());
        boolean statusChanged = newStatus != null && newStatus != previous.getStatus();
        if (!templateChanged && !statusChanged) {
            throw ApiException.triggerUpdateWithoutChange();
        }
        if (statusChanged && newStatus == TriggerStatus.INACTIVO && previous.isSystemRequired()) {
            throw ApiException.systemTriggerCannotBeDisabled();
        }
        if (templateChanged) {
            requireUsableTemplate(newTemplateId);
        }
        Instant now = Instant.now();
        TriggerCatalog updated = new TriggerCatalog(
                previous.getId(), previous.getTriggerId(), previous.getTriggerName(),
                templateChanged ? newTemplateId : previous.getTemplateId(),
                statusChanged ? newStatus : previous.getStatus(),
                previous.getChannel(), adminId, previous.getCreatedAt(), now,
                previous.isSystemRequired(), previous.getVersion());
        try {
            repository.saveAndFlush(updated);
        } catch (OptimisticLockingFailureException exception) {
            throw ApiException.triggerConcurrentlyModified(exception);
        }
        auditService.recordUpdate(previous, updated, adminId, reason);
        cacheSynchronizer.afterCommit(() -> cache.refresh(loadAll()));
        return toEntry(updated);
    }

    private void requireUsableTemplate(final String templateId) {
        TemplateReferenceStatus status = templateValidator.check(templateId);
        if (!status.isAvailable()) {
            throw ApiException.invalidTemplateReference(templateId, status.name());
        }
    }

    private List<TriggerCatalogCacheEntry> loadAll() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing(TriggerCatalog::getCreatedAt))
                .map(TriggerCatalogService::toEntry)
                .toList();
    }

    private static TriggerCatalogCacheEntry toEntry(final TriggerCatalog trigger) {
        return new TriggerCatalogCacheEntry(
                trigger.getTriggerId(), trigger.getTriggerName(), trigger.getTemplateId(),
                trigger.getStatus(), trigger.getChannel(), trigger.isSystemRequired(),
                trigger.getUpdatedByAdminId(), trigger.getUpdatedAt());
    }
}
