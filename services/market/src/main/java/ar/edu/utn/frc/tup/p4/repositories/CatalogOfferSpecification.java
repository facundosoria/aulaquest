package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.CatalogSort;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Database filter and order of the storefront and management catalog
 * listings, so a course catalog is searched, ordered and paged by the
 * database instead of in memory. The order is set on the entity query only,
 * the count query of a page stays unsorted.
 */
public final class CatalogOfferSpecification {

    /** Rank of a running offer in the management order. */
    public static final int RANK_ACTIVE = 0;

    /** Rank of a paused offer in the management order. */
    public static final int RANK_INACTIVE = 1;

    /** Rank of an expired offer in the management order. */
    public static final int RANK_EXPIRED = 2;

    /** Offer id attribute, the tie breaker of every order. */
    private static final String ID = "id";

    private CatalogOfferSpecification() {
    }

    /**
     * Offers a student can see and buy now. The current cohort cutoff is one
     * value for the whole course, so the caller answers an empty page when it
     * has already passed and this filter only checks the stored deadlines,
     * like {@code OfferPublicationAvailability.isAvailable}.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param itemType category to keep, null for all
     * @param search name or description search, see {@link NameSearch}
     * @param budget coins the student can spend, null for no limit
     * @param sort requested order, null for most purchased first
     * @param now evaluation instant
     * @return specification for a paged repository query
     */
    public static Specification<CourseCatalogOfferEntity> storefront(
            UUID organizationId, String courseId, ItemType itemType, String search,
            Integer budget, CatalogSort sort, LocalDateTime now) {
        return (root, query, cb) -> {
            List<Predicate> predicates = scope(root, cb, organizationId, courseId, itemType, search);
            predicates.add(effectivelyActive(root, cb));
            predicates.add(cb.not(expired(root, cb, now)));
            if (budget != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("coinPrice"), budget));
                predicates.add(cb.or(cb.isNull(root.get("totalStock")),
                        cb.greaterThan(root.get("availableStock"), 0)));
            }
            List<Order> order = new ArrayList<>();
            CatalogSort storefrontSort = sort == null ? CatalogSort.FEATURED : sort;
            // "Most recent" orders by the tie alone: only that sort breaks
            // ties newest first.
            addSort(order, root, cb, storefrontSort, storefrontSort == CatalogSort.RECENT);
            orderEntityQuery(query, order);
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /**
     * Every offer of the course as the professor manages it, deleted ones
     * included: active first, then paused, then expired, and the requested
     * order inside each group.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param itemType category to keep, null for all
     * @param search name or description search, see {@link NameSearch}
     * @param rank publication state rank to keep ({@link #RANK_ACTIVE} ...),
     *     null for all
     * @param sort requested order inside each state, null for oldest first
     * @param now evaluation instant
     * @return specification for a paged repository query
     */
    public static Specification<CourseCatalogOfferEntity> management(
            UUID organizationId, String courseId, ItemType itemType, String search,
            Integer rank, CatalogSort sort, LocalDateTime now) {
        return (root, query, cb) -> {
            List<Predicate> predicates = scope(root, cb, organizationId, courseId, itemType, search);
            Expression<Integer> state = cb.<Integer>selectCase()
                    .when(expired(root, cb, now), RANK_EXPIRED)
                    .when(effectivelyActive(root, cb), RANK_ACTIVE)
                    .otherwise(RANK_INACTIVE);
            if (rank != null) {
                predicates.add(cb.equal(state, rank));
            }
            List<Order> order = new ArrayList<>();
            order.add(cb.asc(state));
            addSort(order, root, cb, sort, true);
            orderEntityQuery(query, order);
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static List<Predicate> scope(Root<CourseCatalogOfferEntity> root, CriteriaBuilder cb,
                                         UUID organizationId, String courseId, ItemType itemType, String search) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("organizationId"), organizationId));
        predicates.add(cb.equal(root.get("courseId"), courseId));
        if (itemType != null) {
            predicates.add(cb.equal(root.get("itemType"), itemType));
        }
        Predicate name = NameSearch.contains(cb, root.get("customName"), search);
        if (name != null) {
            predicates.add(cb.or(name, NameSearch.contains(cb, root.get("customDescription"), search)));
        }
        return predicates;
    }

    /**
     * Manual active flag set and not deleted, as
     * {@code CourseCatalogOfferEntity.isEffectivelyActive}.
     *
     * @param root offer root
     * @param cb criteria builder
     * @return the predicate
     */
    private static Predicate effectivelyActive(Root<CourseCatalogOfferEntity> root, CriteriaBuilder cb) {
        Path<Boolean> deleted = root.get("deleted");
        return cb.and(cb.isTrue(root.get("active")), cb.or(cb.isNull(deleted), cb.isFalse(deleted)));
    }

    /**
     * Marked as expired, or running past its stored deadline or stored cohort
     * cutoff. The stored deadline already holds the own duration since
     * activation ({@code OfferPublicationTimeline.start}).
     *
     * @param root offer root
     * @param cb criteria builder
     * @param now evaluation instant
     * @return the predicate
     */
    private static Predicate expired(Root<CourseCatalogOfferEntity> root, CriteriaBuilder cb, LocalDateTime now) {
        Path<LocalDateTime> expiresAt = root.get("publicationExpiresAt");
        Path<LocalDateTime> cutoffAt = root.get("publicationCohortCutoffAt");
        Predicate pastDeadline = cb.or(
                cb.and(cb.isNotNull(expiresAt), cb.lessThanOrEqualTo(expiresAt, now)),
                cb.and(cb.isNotNull(cutoffAt), cb.lessThanOrEqualTo(cutoffAt, now)));
        return cb.or(cb.isNotNull(root.get("publicationExpiredAt")),
                cb.and(effectivelyActive(root, cb), pastDeadline));
    }

    private static void addSort(List<Order> order, Root<CourseCatalogOfferEntity> root, CriteriaBuilder cb,
                                CatalogSort sort, boolean newestFirst) {
        Path<Long> id = root.get(ID);
        Order tie = newestFirst ? cb.desc(id) : cb.asc(id);
        if (sort == null) {
            order.add(cb.asc(id));
            return;
        }
        Path<Integer> price = root.get("coinPrice");
        switch (sort) {
            case FEATURED, SOLD -> {
                Path<Integer> sold = root.get("unitsSold");
                order.add(cb.asc(cb.selectCase().when(cb.isNull(sold), 1).otherwise(0)));
                order.add(cb.desc(sold));
            }
            case PRICE_ASC, PRICE_DESC -> {
                order.add(cb.asc(cb.selectCase().when(cb.isNull(price), 1).otherwise(0)));
                order.add(sort == CatalogSort.PRICE_ASC ? cb.asc(price) : cb.desc(price));
            }
            case NAME -> order.add(cb.asc(NameSearch.folded(cb, cb.coalesce(root.<String>get("customName"), ""))));
            default -> {
                // RECENT: the tie alone.
            }
        }
        order.add(tie);
    }

    private static void orderEntityQuery(CriteriaQuery<?> query, List<Order> order) {
        if (query != null && !Long.class.equals(query.getResultType()) && !long.class.equals(query.getResultType())) {
            query.orderBy(order);
        }
    }
}
