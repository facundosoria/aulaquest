package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.GoalListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Database filtering and deterministic ordering for goal pages. */
public final class GoalListSpecification {
    /** Whole percentage multiplier. */
    private static final int PERCENT = 100;

    /**
     * Statuses the professor's default order puts last: the goal is over
     * or closing its coins.
     */
    private static final List<GoalStatus> FINISHED_STATUSES = List.of(GoalStatus.CANCELLED, GoalStatus.FAILED,
            GoalStatus.FORFEITING, GoalStatus.SETTLING);

    private GoalListSpecification() {
    }

    /**
     * Scopes results and totals to the course and audience.
     *
     * @param organizationId organization the goals must belong to
     * @param courseId course cohort identifier
     * @param filter requested filters and ordering
     * @param studentView excludes drafts when true
     * @return specification suitable for a paged repository query
     */
    public static Specification<GoalEntity> matching(UUID organizationId, String courseId, GoalListQuery filter,
            boolean studentView) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), organizationId));
            predicates.add(cb.equal(root.get("courseId"), courseId));
            predicates.add(cb.isFalse(root.get("deleted")));
            predicates.add(root.get("status").in(filter.statuses()));
            if (studentView) {
                predicates.add(cb.notEqual(root.get("status"), GoalStatus.DRAFT));
            }
            if (filter.benefitType() != null) {
                predicates.add(cb.equal(root.get("benefitType"), filter.benefitType()));
            }
            if (filter.contributionModes() != null && !filter.contributionModes().isEmpty()) {
                predicates.add(root.get("contributionMode").in(filter.contributionModes()));
            }
            Expression<String> title = NameSearch.folded(cb, root.get("title"));
            Predicate search = NameSearch.contains(cb, root.get("title"), filter.search());
            if (search != null) {
                predicates.add(search);
            }
            if (query != null && !Long.class.equals(query.getResultType())) {
                applyOrder(query, cb, root, filter, title, studentView);
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /**
     * Orders the page: the professor's default puts finished goals last,
     * newest first; any other case follows the requested order.
     *
     * @param query query being built
     * @param cb criteria builder of the query
     * @param root goal root of the query
     * @param filter requested filters and ordering
     * @param title folded title expression
     * @param studentView whether the student is listing
     */
    private static void applyOrder(CriteriaQuery<?> query, CriteriaBuilder cb, Root<GoalEntity> root,
            GoalListQuery filter, Expression<String> title, boolean studentView) {
        if (filter.order() == null && !studentView) {
            query.orderBy(cb.asc(finishedLast(cb, root)), cb.desc(root.get("createdAt")),
                    cb.desc(root.get("id")));
        } else {
            query.orderBy(order(cb, root, filter, title), cb.asc(root.get("id")));
        }
    }

    /**
     * Rank of a goal in the professor's default order: 0 while it runs or
     * waits (draft, open, funded), 1 once it is over (cancelled, failed,
     * forfeiting or settling), so the finished ones go last.
     *
     * @param cb criteria builder of the query
     * @param root goal root of the query
     * @return 1 for a finished goal, 0 otherwise
     */
    private static Expression<Integer> finishedLast(CriteriaBuilder cb, Root<GoalEntity> root) {
        return cb.<Integer>selectCase()
                .when(root.get("status").in(FINISHED_STATUSES), 1)
                .otherwise(0);
    }

    private static jakarta.persistence.criteria.Order order(CriteriaBuilder cb, Root<GoalEntity> root,
            GoalListQuery filter, Expression<String> title) {
        return switch (filter.order() == null ? GoalListQuery.Order.CLOSES_AT : filter.order()) {
            case NAME -> cb.asc(title);
            case CLOSES_AT -> cb.asc(root.get("closesAt"));
            case PROGRESS -> cb.desc(cb.function("floor", BigDecimal.class,
                    cb.quot(cb.prod(root.<BigDecimal>get("confirmedAmount"), BigDecimal.valueOf(PERCENT)),
                            root.<BigDecimal>get("targetAmount"))));
        };
    }

}
