package com.utn.socialnotifications.notifications.category.cache;

import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Immutable view of the whole category catalog: the categories in filter order and the category
 * each notification type resolves to.
 *
 * <p>A type resolves to its mapped category only while that category is active. A type with no
 * mapping, a type mapped to an inactive category and a {@code null} type all resolve to
 * {@link CategorySpecs#OTHER}, so a notification is never hidden by a catalog change.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CategoryCatalogSnapshot {

    /** Empty catalog, used before the first load. */
    private static final CategoryCatalogSnapshot EMPTY_SNAPSHOT = new CategoryCatalogSnapshot(List.of());

    /** Every category, active or not, in filter order. */
    private final List<CategoryView> orderedCategories;

    /** Category each mapped type resolves to; types of inactive categories are left out. */
    private final Map<String, String> resolvedCategoryByType;

    /**
     * Builds the snapshot.
     *
     * @param views categories in filter order, each with its mapped types.
     */
    public CategoryCatalogSnapshot(final List<CategoryView> views) {
        this.orderedCategories = List.copyOf(views);
        Map<String, String> resolved = new HashMap<>();
        for (CategoryView view : views) {
            if (view.active()) {
                view.types().forEach(type -> resolved.put(type, view.code()));
            }
        }
        this.resolvedCategoryByType = Map.copyOf(resolved);
    }

    /**
     * Returns the empty snapshot.
     *
     * @return snapshot without categories.
     */
    public static CategoryCatalogSnapshot empty() {
        return EMPTY_SNAPSHOT;
    }

    /**
     * Gets every category in filter order.
     *
     * @return categories, active and inactive.
     */
    public List<CategoryView> categories() {
        return orderedCategories;
    }

    /**
     * Tells whether the snapshot holds no category.
     *
     * @return {@code true} before the first load or when the table is empty.
     */
    public boolean isEmpty() {
        return orderedCategories.isEmpty();
    }

    /**
     * Resolves the category of a notification type.
     *
     * @param notificationType stored type, may be {@code null}.
     * @return the active category code, or {@link CategorySpecs#OTHER}.
     */
    public String categoryOf(final String notificationType) {
        if (notificationType == null) {
            return CategorySpecs.OTHER;
        }
        return resolvedCategoryByType.getOrDefault(notificationType, CategorySpecs.OTHER);
    }

    /**
     * Finds one category by code.
     *
     * @param code category code.
     * @return the category when it exists.
     */
    public Optional<CategoryView> find(final String code) {
        return orderedCategories.stream().filter(view -> view.code().equals(code)).findFirst();
    }

    /**
     * Lists the types that resolve to a category other than {@link CategorySpecs#OTHER}. Everything
     * outside this set, {@code null} included, resolves to {@code OTHER}.
     *
     * @return types resolved to a non-fallback active category.
     */
    public Set<String> typesOutsideOther() {
        return resolvedCategoryByType.entrySet().stream()
                .filter(entry -> !CategorySpecs.OTHER.equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Lists the types that resolve to one category.
     *
     * @param code category code.
     * @return resolved types; empty for an unknown or inactive category.
     */
    public Set<String> typesResolvedTo(final String code) {
        return resolvedCategoryByType.entrySet().stream()
                .filter(entry -> entry.getValue().equals(code))
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }
}
