package com.utn.socialnotifications.notifications.filter;

import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreferenceCategory;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds the category list of the bell filter: only the categories the user has notifications in,
 * with their totals, in catalog order.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class NotificationCategorySummaryService {

    /** Label of {@code OTHER} when the catalog has not been loaded. */
    private static final String OTHER_FALLBACK_LABEL = "Otros";

    /** Bell persistence. */
    private final UserNotificationRepository repository;

    /** Category catalog. */
    private final NotificationCategoryCatalog catalog;

    /**
     * Creates the service.
     *
     * @param userNotifications bell persistence.
     * @param categoryCatalog category catalog.
     */
    public NotificationCategorySummaryService(final UserNotificationRepository userNotifications,
                                              final NotificationCategoryCatalog categoryCatalog) {
        this.repository = userNotifications;
        this.catalog = categoryCatalog;
    }

    /**
     * Summarizes a user's active notifications in one organization.
     *
     * @param userId owner.
     * @param organizationId caller organization.
     * @return categories with at least one notification, in filter order.
     */
    @Transactional(readOnly = true)
    public List<CategorySummary> summarize(final UUID userId, final UUID organizationId) {
        CategoryCatalogSnapshot snapshot = catalog.snapshot();
        Map<String, NotificationTypeCount> totals = repository.countByType(userId, organizationId).stream()
                .collect(Collectors.toMap(
                        count -> NotificationPreferenceCategory.toPalCategory(
                                snapshot.categoryOf(count.notificationType())),
                        Function.identity(), NotificationTypeCount::plus));
        return totals.entrySet().stream()
                .map(entry -> summary(snapshot, entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingInt(CategorySummary::sortOrder).thenComparing(CategorySummary::code))
                .toList();
    }

    private static CategorySummary summary(final CategoryCatalogSnapshot snapshot, final String code,
                                           final NotificationTypeCount count) {
        return NotificationPreferenceCategory.catalogCodesOf(code).stream()
                .flatMap(catalogCode -> snapshot.find(catalogCode).stream())
                .findFirst()
                .map(view -> new CategorySummary(code, palLabel(code, view.defaultLabel()), view.sortOrder(),
                        count.total(), count.unread()))
                .orElseGet(() -> new CategorySummary(code, palLabel(code, null), Integer.MAX_VALUE,
                        count.total(), count.unread()));
    }

    private static String palLabel(final String code, final String fallback) {
        return switch (code) {
            case NotificationPreferenceCategory.MENSAJES -> "Mensajes";
            case NotificationPreferenceCategory.DESAFIOS -> "Desafíos";
            case NotificationPreferenceCategory.NOTAS -> "Notas";
            case NotificationPreferenceCategory.SUBASTAS -> "Subastas";
            case NotificationPreferenceCategory.SISTEMA -> "Sistema";
            case NotificationPreferenceCategory.COMUNIDAD -> "Comunidad";
            case "ALERTS", "ALERTAS" -> "Alertas";
            default -> fallback != null ? fallback : (CategorySpecs.OTHER.equals(code) ? OTHER_FALLBACK_LABEL : code);
        };
    }
}
