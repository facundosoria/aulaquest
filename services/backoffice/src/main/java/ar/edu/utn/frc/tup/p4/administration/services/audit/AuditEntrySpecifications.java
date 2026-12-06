package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Nulls;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Database-only filtering and stable ordering of organization audit entries. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AuditEntrySpecifications {

    /** Instant attribute used by filters and tie-breaking. */
    private static final String OCCURRED_AT = "occurredAt";
    /** Literal LIKE escape character. */
    private static final char LIKE_ESCAPE = '\\';

    /** Builds all predicates, always including organization isolation.
     * @param filter normalized query filters
     * @param organizationId required owning organization
     * @return combined database predicate
     */
    public static Specification<AuditEntry> of(AuditHistoryFilter filter, UUID organizationId) {
        Objects.requireNonNull(organizationId, "Audit reads require an organization");
        Objects.requireNonNull(filter, "Audit filters must not be null");
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("organizationId"), organizationId));
            if (filter.resource() != null) {
                predicates.add(builder.equal(root.get("entityKey"), filter.resource()));
            }
            if (filter.actorId() != null) {
                predicates.add(builder.equal(root.get("actorId"), filter.actorId()));
            }
            appendTypePredicates(predicates, filter, root, builder);
            if (filter.courseId() != null) {
                predicates.add(builder.equal(root.get("courseId"), filter.courseId()));
            }
            if (filter.from() != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get(OCCURRED_AT), filter.from()));
            }
            if (filter.to() != null) {
                predicates.add(builder.lessThanOrEqualTo(root.get(OCCURRED_AT), filter.to()));
            }
            appendTextPredicate(predicates, filter, root, builder);
            return builder.and(predicates.toArray(new Predicate[0]));
        };
    }

    /** Adds the accepted event and entity types, and the event types left out.
     * @param predicates conjunction being assembled
     * @param filter normalized query
     * @param root audit entity root
     * @param builder criteria factory
     */
    private static void appendTypePredicates(List<Predicate> predicates, AuditHistoryFilter filter,
            Root<AuditEntry> root, CriteriaBuilder builder) {
        if (!filter.eventTypes().isEmpty()) {
            predicates.add(root.get("eventType").in(filter.eventTypes()));
        }
        if (!filter.excludedEventTypes().isEmpty()) {
            predicates.add(builder.not(root.get("eventType").in(filter.excludedEventTypes())));
        }
        if (!filter.entityTypes().isEmpty()) {
            predicates.add(root.get("entityType").in(filter.entityTypes()));
        }
    }

    /** Adds the optional literal search across historical row fields.
     * @param predicates conjunction being assembled
     * @param filter normalized query
     * @param root audit entity root
     * @param builder criteria factory
     */
    private static void appendTextPredicate(List<Predicate> predicates, AuditHistoryFilter filter,
            Root<AuditEntry> root, CriteriaBuilder builder) {
        if (filter.text() != null) {
            String pattern = "%" + escapeLike(filter.text().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(builder.or(
                    builder.like(builder.lower(root.get("entityKey")), pattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("entityLabel")), pattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("actorName")), pattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("reason")), pattern, LIKE_ESCAPE),
                    builder.equal(root.get("actorId"), filter.text())));
        }
    }

    /** Applies stable ordering without contaminating the count query.
     * @param sort public field and optional direction
     * @return order-only specification for an unsorted pageable
     */
    public static Specification<AuditEntry> orderedBy(String sort) {
        AuditSortField field = AuditSortField.field(sort);
        boolean descending = AuditSortField.isDescending(sort);
        return (root, query, builder) -> {
            if (!isCountQuery(query.getResultType())) {
                query.orderBy(buildOrders(builder, root, field, descending));
            }
            return null;
        };
    }

    /** Identifies Hibernate/Spring Data count queries.
     * @param resultType JPA query result type
     * @return true for count projections
     */
    private static boolean isCountQuery(Class<?> resultType) {
        return Long.class.equals(resultType) || long.class.equals(resultType);
    }

    /** Builds deterministic ordering clauses with NULLS LAST for author names.
     * @param builder JPA criteria builder
     * @param root root audit entry path
     * @param field validated sort field
     * @param descending sort direction flag
     * @return ordered list of JPA order clauses
     */
    private static List<Order> buildOrders(CriteriaBuilder builder,
                                           Root<AuditEntry> root,
                                           AuditSortField field,
                                           boolean descending) {
        List<Order> orders = new ArrayList<>();
        orders.add(primaryOrder(builder, root, field, descending));
        if (field != AuditSortField.OCCURRED_AT) {
            orders.add(builder.desc(root.get(OCCURRED_AT)));
        }
        orders.add(builder.desc(root.get("id")));
        return orders;
    }

    /** Builds the primary sort expression with case folding and null placement.
     * @param builder JPA criteria builder
     * @param root root audit entry path
     * @param field validated sort field
     * @param descending sort direction flag
     * @return primary JPA order clause
     */
    private static Order primaryOrder(CriteriaBuilder builder,
                                      Root<AuditEntry> root,
                                      AuditSortField field,
                                      boolean descending) {
        Expression<?> primary = root.get(field.getAttribute());
        if (field == AuditSortField.ACTOR_NAME || field == AuditSortField.ENTITY_NAME) {
            primary = builder.lower(root.get(field.getAttribute()));
        }
        if (field == AuditSortField.ACTOR_NAME) {
            return descending ? builder.desc(primary, Nulls.LAST) : builder.asc(primary, Nulls.LAST);
        }
        return descending ? builder.desc(primary) : builder.asc(primary);
    }

    /** Escapes every LIKE metacharacter before adding partial-match wildcards.
     * @param value literal search text
     * @return escaped literal
     */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
