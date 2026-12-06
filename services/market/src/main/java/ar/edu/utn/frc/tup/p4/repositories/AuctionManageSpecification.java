package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionDraftSort;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Database filter and order of the staff auction list, every state of the
 * course in one page, so the professor screen never reads the whole list.
 * The order is set on the entity query only, the count query of a page stays
 * unsorted.
 */
public final class AuctionManageSpecification {

    /** Rank of the running auctions in the schedule order. */
    private static final int RANK_OPEN = 0;

    /** Rank of the scheduled auctions in the schedule order. */
    private static final int RANK_SCHEDULED = 1;

    /** Rank of the drafts in the schedule order. */
    private static final int RANK_DRAFT = 2;

    /** Rank of the ended and cancelled auctions in the schedule order. */
    private static final int RANK_OVER = 3;

    private AuctionManageSpecification() {
    }

    /**
     * Auctions of the course in the given states, mode and lot name search.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param statuses states to include
     * @param mode mode to keep, null for both
     * @param search lot name search, see {@link NameSearch}
     * @param sort requested order: {@code SCHEDULE} puts open ones first by
     *     nearest close, then scheduled by nearest opening, then drafts, then
     *     ended and cancelled ones latest first
     * @return specification for a paged repository query
     */
    public static Specification<AuctionEntity> matching(UUID organizationId, String courseId,
            Collection<AuctionStatus> statuses, AuctionMode mode, String search, AuctionDraftSort sort) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), organizationId));
            predicates.add(cb.equal(root.get("courseId"), courseId));
            predicates.add(root.get("status").in(statuses));
            if (mode != null) {
                predicates.add(cb.equal(root.get("mode"), mode));
            }
            Predicate name = NameSearch.contains(cb, root.get("itemSnapshot").get("itemName"), search);
            if (name != null) {
                predicates.add(name);
            }
            if (query != null && !Long.class.equals(query.getResultType())
                    && !long.class.equals(query.getResultType())) {
                query.orderBy(order(root, cb, sort));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /**
     * Order of the page; the id is the final tie breaker so pages are stable.
     *
     * @param root auction root
     * @param cb criteria builder
     * @param sort requested order
     * @return the order clauses
     */
    private static List<Order> order(Root<AuctionEntity> root, CriteriaBuilder cb, AuctionDraftSort sort) {
        List<Order> order = new ArrayList<>();
        switch (sort) {
            case UPDATED_DESC -> order.add(cb.desc(root.get("updatedAt")));
            case CREATED_DESC -> order.add(cb.desc(root.get("createdAt")));
            default -> addSchedule(order, root, cb);
        }
        order.add(cb.asc(root.get("id")));
        return order;
    }

    private static void addSchedule(List<Order> order, Root<AuctionEntity> root, CriteriaBuilder cb) {
        Path<AuctionStatus> status = root.get("status");
        Expression<Integer> rank = cb.<Integer>selectCase()
                .when(cb.equal(status, AuctionStatus.OPEN), RANK_OPEN)
                .when(cb.equal(status, AuctionStatus.SCHEDULED), RANK_SCHEDULED)
                .when(cb.equal(status, AuctionStatus.DRAFT), RANK_DRAFT)
                .otherwise(RANK_OVER);
        Path<LocalDateTime> endsAt = root.get("endsAt");
        Expression<LocalDateTime> soonest = cb.<LocalDateTime>selectCase()
                .when(cb.equal(status, AuctionStatus.SCHEDULED), root.<LocalDateTime>get("scheduledStartAt"))
                .when(cb.equal(rank, RANK_OVER), cb.nullLiteral(LocalDateTime.class))
                .otherwise(endsAt);
        Expression<LocalDateTime> latest = cb.<LocalDateTime>selectCase()
                .when(cb.equal(rank, RANK_OVER), cb.coalesce(endsAt, root.<LocalDateTime>get("updatedAt")))
                .otherwise(cb.nullLiteral(LocalDateTime.class));
        order.add(cb.asc(rank));
        // H2 and PostgreSQL sort NULL apart: an undated auction goes last on both.
        order.add(cb.asc(nullsLast(cb, soonest)));
        order.add(cb.asc(soonest));
        order.add(cb.asc(nullsLast(cb, latest)));
        order.add(cb.desc(latest));
    }

    /**
     * Sort key that puts a missing instant after every present one.
     *
     * @param cb criteria builder
     * @param instant ordered instant, may be null
     * @return 1 for a null instant, 0 otherwise
     */
    private static Expression<Integer> nullsLast(CriteriaBuilder cb, Expression<LocalDateTime> instant) {
        return cb.<Integer>selectCase().when(cb.isNull(instant), 1).otherwise(0);
    }
}
