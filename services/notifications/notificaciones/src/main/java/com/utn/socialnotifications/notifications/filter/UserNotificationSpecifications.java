package com.utn.socialnotifications.notifications.filter;

import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreferenceCategory;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/**
 * JPA criteria for the bell list.
 *
 * <p>A category is turned into the types that resolve to it in the current catalog snapshot.
 * {@code OTHER} is the complement: rows with no type, or with a type that resolves to no other
 * active category. That keeps the filter consistent with the {@code category} the DTO reports.
 */
@SuppressWarnings("PMD.CommentSize")
public final class UserNotificationSpecifications {

    /** Entity attribute names. */
    private static final String USER_ID = "userId";

    /** Archived flag attribute. */
    private static final String ARCHIVED = "archived";

    /** Read flag attribute. */
    private static final String READ = "read";

    /** Creation timestamp attribute. */
    private static final String CREATED_AT = "createdAt";

    /** Notification type attribute. */
    private static final String TYPE = "notificationType";

    /** Normalized search text attribute. */
    private static final String SEARCH_TEXT = "searchText";

    /** Escape character of LIKE patterns. */
    private static final char LIKE_ESCAPE = '\\';

    private UserNotificationSpecifications() {
        // Static factory only.
    }

    /**
     * Builds a filtered bell query scoped to both user and organization.
     *
     * @param userId owner of the notifications.
     * @param organizationId caller organization.
     * @param filter validated filter.
     * @param catalog category catalog used to resolve categories into types.
     * @return the specification; archived and out-of-scope rows are always excluded.
     */
    public static Specification<UserNotification> matching(final UUID userId, final UUID organizationId,
                                                           final NotificationFilter filter,
                                                           final CategoryCatalogSnapshot catalog) {
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get(USER_ID), userId));
            predicates.add(builder.equal(root.get("organizationId"), organizationId));
            predicates.add(builder.isFalse(root.get(ARCHIVED)));
            predicates.add(shownInBell(root.get(TYPE), builder));
            if (filter.unreadOnly()) {
                predicates.add(builder.isFalse(root.get(READ)));
            }
            if (filter.createdFrom() != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get(CREATED_AT), filter.createdFrom()));
            }
            if (filter.createdBefore() != null) {
                predicates.add(builder.lessThan(root.get(CREATED_AT), filter.createdBefore()));
            }
            if (!filter.categories().isEmpty()) {
                predicates.add(inCategories(root.get(TYPE), builder, filter.categories(), catalog));
            }
            Path<String> searchText = root.get(SEARCH_TEXT);
            Path<Instant> createdAt = root.get(CREATED_AT);
            filter.searchTerms().forEach(term -> predicates.add(matches(term, searchText, createdAt, builder)));
            return builder.and(predicates.toArray(new Predicate[0]));
        };
    }

    /**
     * Leaves out chat messages and mentions: the chat button counts them, and their rows only feed the
     * personal Telegram copy. See {@link UserNotification#CHAT_ONLY_TYPES}.
     *
     * @param type notification type attribute.
     * @param builder criteria builder.
     * @return the condition for a row the bell shows.
     */
    private static Predicate shownInBell(final Path<String> type, final CriteriaBuilder builder) {
        return builder.or(builder.isNull(type), builder.not(type.in(UserNotification.CHAT_ONLY_TYPES)));
    }

    private static Predicate inCategories(final Path<String> type, final CriteriaBuilder builder,
                                          final Set<String> categories, final CategoryCatalogSnapshot catalog) {
        Set<String> types = new HashSet<>();
        categories.stream()
                .filter(code -> !CategorySpecs.OTHER.equals(code))
                .forEach(code -> types.addAll(typesOf(code, catalog)));
        List<Predicate> alternatives = new ArrayList<>();
        if (!types.isEmpty()) {
            alternatives.add(type.in(types));
        }
        if (categories.contains(CategorySpecs.OTHER)
                || categories.contains(NotificationPreferenceCategory.toPalCategory(CategorySpecs.OTHER))) {
            alternatives.add(other(type, builder, catalog.typesOutsideOther()));
        }
        if (alternatives.isEmpty()) {
            return builder.disjunction();
        }
        return builder.or(alternatives.toArray(new Predicate[0]));
    }

    /**
     * Types a code selects. A bell tab ({@code SISTEMA}, {@code NOTAS}...) takes every catalog category
     * the bell labels with it, the admin-created ones included; a catalog code takes its own types.
     *
     * @param code bell tab or catalog category code.
     * @param catalog current category catalog.
     * @return the notification types the code selects.
     */
    private static Set<String> typesOf(final String code, final CategoryCatalogSnapshot catalog) {
        if (!NotificationPreferenceCategory.ALL.contains(code)) {
            return catalog.typesResolvedTo(code);
        }
        Set<String> types = new HashSet<>();
        for (CategoryView view : catalog.categories()) {
            if (!CategorySpecs.OTHER.equals(view.code())
                    && code.equals(NotificationPreferenceCategory.toPalCategory(view.code()))) {
                types.addAll(catalog.typesResolvedTo(view.code()));
            }
        }
        return types;
    }

    private static Predicate matches(final SearchTerm term, final Path<String> searchText,
                                     final Path<Instant> createdAt, final CriteriaBuilder builder) {
        List<Predicate> alternatives = new ArrayList<>();
        term.fragments().forEach(fragment ->
                alternatives.add(builder.like(searchText, "%" + escape(fragment) + "%", LIKE_ESCAPE)));
        if (term.isDate()) {
            alternatives.add(builder.and(
                    builder.greaterThanOrEqualTo(createdAt, term.dayStart()),
                    builder.lessThan(createdAt, term.dayEnd())));
        }
        return builder.or(alternatives.toArray(new Predicate[0]));
    }

    /**
     * Escapes the LIKE wildcards of a search fragment so a typed {@code %} or {@code _} is literal.
     *
     * @param fragment normalized fragment.
     * @return escaped fragment.
     */
    static String escape(final String fragment) {
        StringBuilder escaped = new StringBuilder();
        for (char character : fragment.toCharArray()) {
            if (character == LIKE_ESCAPE || character == '%' || character == '_') {
                escaped.append(LIKE_ESCAPE);
            }
            escaped.append(character);
        }
        return escaped.toString();
    }

    private static Predicate other(final Path<String> type, final CriteriaBuilder builder,
                                   final Set<String> typesOutsideOther) {
        if (typesOutsideOther.isEmpty()) {
            return builder.conjunction();
        }
        return builder.or(builder.isNull(type), builder.not(type.in(typesOutsideOther)));
    }
}
