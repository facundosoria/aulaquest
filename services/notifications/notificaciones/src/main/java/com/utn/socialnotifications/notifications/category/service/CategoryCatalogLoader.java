package com.utn.socialnotifications.notifications.category.service;

import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.category.model.NotificationCategory;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryRepository;
import com.utn.socialnotifications.notifications.category.repository.NotificationTypeCategoryRepository;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads the category catalog from the database into {@link NotificationCategoryCatalog}.
 *
 * <p>It runs on startup, after every admin change commits, and on a fixed delay
 * ({@code app.notifications.categories.refresh-ms}, one minute by default) so every replica
 * picks up changes another replica made.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class CategoryCatalogLoader {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CategoryCatalogLoader.class);

    /** Category persistence. */
    private final NotificationCategoryRepository categories;

    /** Mapping persistence. */
    private final NotificationTypeCategoryRepository mappings;

    /** In-memory catalog. */
    private final NotificationCategoryCatalog catalog;

    /**
     * Creates the loader.
     *
     * @param categoryRepository category persistence.
     * @param mappingRepository mapping persistence.
     * @param categoryCatalog in-memory catalog.
     */
    public CategoryCatalogLoader(final NotificationCategoryRepository categoryRepository,
                                 final NotificationTypeCategoryRepository mappingRepository,
                                 final NotificationCategoryCatalog categoryCatalog) {
        this.categories = categoryRepository;
        this.mappings = mappingRepository;
        this.catalog = categoryCatalog;
    }

    /**
     * Loads the catalog once the application is ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        refreshQuietly();
    }

    /**
     * Reloads the catalog on a fixed delay.
     */
    @Scheduled(fixedDelayString = "${app.notifications.categories.refresh-ms:60000}",
            initialDelayString = "${app.notifications.categories.refresh-ms:60000}")
    public void scheduledRefresh() {
        refreshQuietly();
    }

    /**
     * Reads both tables and replaces the in-memory snapshot.
     *
     * @return the snapshot now in use.
     */
    @Transactional(readOnly = true)
    public CategoryCatalogSnapshot reload() {
        Map<String, List<String>> typesByCategory = mappings.findAllByOrderByNotificationTypeAsc().stream()
                .collect(Collectors.groupingBy(NotificationTypeCategory::getCategoryCode,
                        Collectors.mapping(NotificationTypeCategory::getNotificationType, Collectors.toList())));
        List<CategoryView> views = categories.findAllByOrderBySortOrderAscCodeAsc().stream()
                .map(category -> toView(category, typesByCategory.getOrDefault(category.getCode(), List.of())))
                .toList();
        CategoryCatalogSnapshot snapshot = new CategoryCatalogSnapshot(views);
        catalog.refresh(snapshot);
        return snapshot;
    }

    private void refreshQuietly() {
        try {
            reload();
        } catch (RuntimeException failure) {
            LOGGER.warn("Could not reload the notification category catalog; keeping the previous one.", failure);
        }
    }

    private static CategoryView toView(final NotificationCategory category, final List<String> types) {
        return new CategoryView(category.getCode(), category.getDefaultLabel(), category.getSortOrder(),
                category.isActive(), category.isSystemDefined(), category.getUpdatedBy(), category.getUpdatedAt(),
                types);
    }
}
