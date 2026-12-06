package com.utn.socialnotifications.notifications.category.cache;

import java.util.List;
import org.springframework.stereotype.Component;

/**
 * In-memory category catalog used on every bell read. It holds one immutable snapshot that a
 * refresh replaces atomically, so readers never see a half-applied change.
 *
 * <p>The service refreshes it after each admin change commits, on startup, and on a fixed delay so
 * replicas that did not handle the change catch up.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class NotificationCategoryCatalog {

    /** Current snapshot. */
    private volatile CategoryCatalogSnapshot current;

    /**
     * Creates an empty catalog.
     */
    public NotificationCategoryCatalog() {
        this.current = CategoryCatalogSnapshot.empty();
    }

    /**
     * Replaces the snapshot.
     *
     * @param incoming freshly loaded snapshot.
     */
    public void refresh(final CategoryCatalogSnapshot incoming) {
        this.current = incoming;
    }

    /**
     * Gets the current snapshot.
     *
     * @return snapshot.
     */
    public CategoryCatalogSnapshot snapshot() {
        return current;
    }

    /**
     * Resolves the category of a notification type.
     *
     * @param notificationType stored type, may be {@code null}.
     * @return category code.
     */
    public String categoryOf(final String notificationType) {
        return current.categoryOf(notificationType);
    }

    /**
     * Gets every category in filter order.
     *
     * @return categories, active and inactive.
     */
    public List<CategoryView> categories() {
        return current.categories();
    }
}
