package com.utn.socialnotifications.notifications.category.service;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import com.utn.socialnotifications.notifications.category.model.NotificationCategory;
import com.utn.socialnotifications.notifications.category.model.NotificationCategoryAudit;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryRepository;
import com.utn.socialnotifications.notifications.category.repository.NotificationTypeCategoryRepository;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.CategoryChange;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.CategoryState;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.MappingChange;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.MappingState;
import com.utn.socialnotifications.notifications.triggercatalog.sync.CacheSynchronizer;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin operations on notification categories. Every change is audited and refreshes the
 * in-memory catalog once the transaction commits.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class NotificationCategoryService {

    /** Category persistence. */
    private final NotificationCategoryRepository categories;

    /** Mapping persistence, used to release the types of a deleted category. */
    private final NotificationTypeCategoryRepository mappings;

    /** Audit writer. */
    private final CategoryAuditRecorder audit;

    /** In-memory catalog. */
    private final NotificationCategoryCatalog catalog;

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
     * @param categoryCatalog in-memory catalog.
     * @param catalogLoader catalog loader.
     * @param cacheSynchronizer after-commit hook.
     */
    public NotificationCategoryService(final NotificationCategoryRepository categoryRepository,
                                       final NotificationTypeCategoryRepository mappingRepository,
                                       final CategoryAuditRecorder auditRecorder,
                                       final NotificationCategoryCatalog categoryCatalog,
                                       final CategoryCatalogLoader catalogLoader,
                                       final CacheSynchronizer cacheSynchronizer) {
        this.categories = categoryRepository;
        this.mappings = mappingRepository;
        this.audit = auditRecorder;
        this.catalog = categoryCatalog;
        this.loader = catalogLoader;
        this.synchronizer = cacheSynchronizer;
    }

    /**
     * Lists every category with its mapped types, active or not.
     *
     * @return categories in filter order.
     */
    public List<CategoryView> list() {
        CategoryCatalogSnapshot snapshot = catalog.snapshot();
        if (snapshot.isEmpty()) {
            snapshot = loader.reload();
        }
        return snapshot.categories();
    }

    /**
     * Creates an active category without types.
     *
     * @param request code, label and position.
     * @param adminId admin subject id.
     * @param reason reason the admin gave.
     * @return the created category.
     */
    @Transactional
    public CategoryView create(final NewCategory request, final String adminId, final String reason) {
        requireReason(reason);
        if (!CategorySpecs.isValidCode(request.code())) {
            throw ApiException.invalidCategoryCode("code");
        }
        if (categories.existsById(request.code())) {
            throw ApiException.categoryAlreadyExists(null);
        }
        NotificationCategory created = new NotificationCategory(request.code(), request.defaultLabel(),
                request.sortOrder(), adminId, Instant.now());
        try {
            categories.saveAndFlush(created);
        } catch (DataIntegrityViolationException exception) {
            throw ApiException.categoryAlreadyExists(exception);
        }
        audit.recordCategory(NotificationCategoryAudit.ACTION_CREATE,
                new CategoryChange(null, CategoryState.of(created)), adminId, reason);
        scheduleRefresh();
        return view(created, List.of());
    }

    /**
     * Edits the label, position or active flag of a category.
     *
     * @param code category code.
     * @param edit new values; {@code null} fields are kept.
     * @param adminId admin subject id.
     * @param reason reason the admin gave.
     * @return the updated category.
     */
    @Transactional
    public CategoryView update(final String code, final CategoryEdit edit, final String adminId, final String reason) {
        requireReason(reason);
        NotificationCategory category = categories.findById(code).orElseThrow(ApiException::categoryNotFound);
        if (Boolean.FALSE.equals(edit.active()) && category.isSystemDefined()) {
            throw ApiException.systemCategoryProtected();
        }
        CategoryState before = CategoryState.of(category);
        if (!category.edit(edit.defaultLabel(), edit.sortOrder(), edit.active(), adminId, Instant.now())) {
            throw ApiException.categoryUpdateWithoutChange();
        }
        try {
            categories.saveAndFlush(category);
        } catch (OptimisticLockingFailureException exception) {
            throw ApiException.categoryConcurrentlyModified(exception);
        }
        audit.recordCategory(NotificationCategoryAudit.ACTION_UPDATE,
                new CategoryChange(before, CategoryState.of(category)), adminId, reason);
        scheduleRefresh();
        return view(category, typesOf(code));
    }

    /**
     * Deletes a non-system category. Its types lose their mapping and resolve to {@code OTHER}.
     *
     * @param code category code.
     * @param adminId admin subject id.
     * @param reason reason the admin gave.
     */
    @Transactional
    public void delete(final String code, final String adminId, final String reason) {
        requireReason(reason);
        NotificationCategory category = categories.findById(code).orElseThrow(ApiException::categoryNotFound);
        if (category.isSystemDefined()) {
            throw ApiException.systemCategoryProtected();
        }
        List<NotificationTypeCategory> released = mappings.findByCategoryCode(code);
        released.forEach(mapping -> audit.recordMapping(NotificationCategoryAudit.ACTION_DELETE,
                new MappingChange(MappingState.of(mapping), null), adminId, reason));
        mappings.deleteAll(released);
        mappings.flush();
        audit.recordCategory(NotificationCategoryAudit.ACTION_DELETE,
                new CategoryChange(CategoryState.of(category), null), adminId, reason);
        categories.delete(category);
        try {
            categories.flush();
        } catch (OptimisticLockingFailureException exception) {
            throw ApiException.categoryConcurrentlyModified(exception);
        }
        scheduleRefresh();
    }

    private List<String> typesOf(final String code) {
        return mappings.findByCategoryCode(code).stream()
                .map(NotificationTypeCategory::getNotificationType)
                .sorted()
                .toList();
    }

    private void scheduleRefresh() {
        synchronizer.afterCommit(loader::reload);
    }

    private static void requireReason(final String reason) {
        if (reason == null || reason.isBlank()) {
            throw ApiException.categoryReasonRequired();
        }
    }

    private static CategoryView view(final NotificationCategory category, final List<String> types) {
        return new CategoryView(category.getCode(), category.getDefaultLabel(), category.getSortOrder(),
                category.isActive(), category.isSystemDefined(), category.getUpdatedBy(), category.getUpdatedAt(),
                types);
    }

    /**
     * Values of a new category.
     *
     * @param code stable SCREAMING_SNAKE_CASE key.
     * @param defaultLabel fallback label.
     * @param sortOrder position in the filter list.
     */
    public record NewCategory(String code, String defaultLabel, int sortOrder) {
    }

    /**
     * Requested changes to a category; {@code null} keeps the current value.
     *
     * @param defaultLabel new fallback label.
     * @param sortOrder new position.
     * @param active new active flag.
     */
    public record CategoryEdit(String defaultLabel, Integer sortOrder, Boolean active) {
    }
}
