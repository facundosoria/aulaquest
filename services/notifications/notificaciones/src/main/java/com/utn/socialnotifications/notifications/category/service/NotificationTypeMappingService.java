package com.utn.socialnotifications.notifications.category.service;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import com.utn.socialnotifications.notifications.category.model.NotificationCategoryAudit;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryRepository;
import com.utn.socialnotifications.notifications.category.repository.NotificationTypeCategoryRepository;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.MappingChange;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.MappingState;
import com.utn.socialnotifications.notifications.triggercatalog.sync.CacheSynchronizer;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin operations on the notification type to category mapping.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class NotificationTypeMappingService {

    /** Category persistence, to validate the target category. */
    private final NotificationCategoryRepository categories;

    /** Mapping persistence. */
    private final NotificationTypeCategoryRepository mappings;

    /** Audit writer. */
    private final CategoryAuditRecorder audit;

    /** Catalog loader. */
    private final CategoryCatalogLoader loader;

    /** Defers the cache refresh until commit. */
    private final CacheSynchronizer synchronizer;

    /**
     * Creates the service.
     *
     * @param categoryRepository category persistence.
     * @param mappingRepository mapping persistence.
     * @param auditRecorder audit writer.
     * @param catalogLoader catalog loader.
     * @param cacheSynchronizer after-commit hook.
     */
    public NotificationTypeMappingService(final NotificationCategoryRepository categoryRepository,
                                          final NotificationTypeCategoryRepository mappingRepository,
                                          final CategoryAuditRecorder auditRecorder,
                                          final CategoryCatalogLoader catalogLoader,
                                          final CacheSynchronizer cacheSynchronizer) {
        this.categories = categoryRepository;
        this.mappings = mappingRepository;
        this.audit = auditRecorder;
        this.loader = catalogLoader;
        this.synchronizer = cacheSynchronizer;
    }

    /**
     * Lists every mapping.
     *
     * @return mappings by notification type.
     */
    @Transactional(readOnly = true)
    public List<NotificationTypeCategory> list() {
        return mappings.findAllByOrderByNotificationTypeAsc();
    }

    /**
     * Lists types found in the bell that have no mapping and therefore show up under {@code OTHER}.
     *
     * @return unmapped notification types.
     */
    @Transactional(readOnly = true)
    public List<String> unmappedTypes() {
        return mappings.findUnmappedTypes();
    }

    /**
     * Assigns a type to a category, creating or moving the mapping.
     *
     * @param notificationType notification type.
     * @param categoryCode target category.
     * @param adminId admin subject id.
     * @param reason reason the admin gave.
     * @return the stored mapping.
     */
    @Transactional
    public NotificationTypeCategory assign(final String notificationType, final String categoryCode,
                                           final String adminId, final String reason) {
        requireReason(reason);
        if (!CategorySpecs.isValidCode(notificationType)) {
            throw ApiException.invalidCategoryCode("notification_type");
        }
        if (!categories.existsById(categoryCode)) {
            throw ApiException.categoryNotFound();
        }
        Optional<NotificationTypeCategory> existing = mappings.findById(notificationType);
        if (existing.isEmpty()) {
            NotificationTypeCategory created = new NotificationTypeCategory(notificationType, categoryCode,
                    adminId, Instant.now());
            try {
                mappings.saveAndFlush(created);
            } catch (DataIntegrityViolationException exception) {
                throw ApiException.categoryConcurrentlyModified(exception);
            }
            audit.recordMapping(NotificationCategoryAudit.ACTION_CREATE,
                    new MappingChange(null, MappingState.of(created)), adminId, reason);
            scheduleRefresh();
            return created;
        }
        NotificationTypeCategory mapping = existing.get();
        MappingState before = MappingState.of(mapping);
        if (!mapping.moveTo(categoryCode, adminId, Instant.now())) {
            return mapping;
        }
        try {
            mappings.saveAndFlush(mapping);
        } catch (OptimisticLockingFailureException exception) {
            throw ApiException.categoryConcurrentlyModified(exception);
        }
        audit.recordMapping(NotificationCategoryAudit.ACTION_UPDATE,
                new MappingChange(before, MappingState.of(mapping)), adminId, reason);
        scheduleRefresh();
        return mapping;
    }

    /**
     * Removes the mapping of a type, so it resolves to {@code OTHER}.
     *
     * @param notificationType notification type.
     * @param adminId admin subject id.
     * @param reason reason the admin gave.
     */
    @Transactional
    public void unassign(final String notificationType, final String adminId, final String reason) {
        requireReason(reason);
        NotificationTypeCategory mapping = mappings.findById(notificationType)
                .orElseThrow(ApiException::typeMappingNotFound);
        audit.recordMapping(NotificationCategoryAudit.ACTION_DELETE,
                new MappingChange(MappingState.of(mapping), null), adminId, reason);
        mappings.delete(mapping);
        try {
            mappings.flush();
        } catch (OptimisticLockingFailureException exception) {
            throw ApiException.categoryConcurrentlyModified(exception);
        }
        scheduleRefresh();
    }

    private void scheduleRefresh() {
        synchronizer.afterCommit(loader::reload);
    }

    private static void requireReason(final String reason) {
        if (reason == null || reason.isBlank()) {
            throw ApiException.categoryReasonRequired();
        }
    }
}
