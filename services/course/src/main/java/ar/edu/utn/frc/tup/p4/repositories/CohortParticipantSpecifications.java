package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortParticipantView;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Criteria for the cohort participants list.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CohortParticipantSpecifications {

    /** Stable order: students first, then last name, first name and id. */
    public static final Sort PARTICIPANT_ORDER = Sort.by(
            Sort.Order.desc("role"),
            Sort.Order.asc("lastName"),
            Sort.Order.asc("firstName"),
            Sort.Order.asc("id"));

    /** Escape character for LIKE patterns. */
    private static final char LIKE_ESCAPE = '\\';

    /** Name of the active flag attribute. */
    private static final String ACTIVE = "active";

    private CohortParticipantSpecifications() {
    }

    /**
     * Builds the specification matching every non null filter.
     *
     * @param filter normalized filters
     * @return participants specification
     */
    public static Specification<CohortParticipantView> matching(CohortParticipantFilter filter) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("courseCohortId"), filter.cohortId()));
            if (filter.role() != null) {
                predicates.add(cb.equal(root.get("role"), filter.role()));
            }
            if (!filter.statuses().isEmpty()) {
                predicates.add(root.get("status").in(filter.statuses()));
            }
            if (filter.groupId() != null) {
                predicates.add(cb.exists(activeMembership(root, query, cb, filter.groupId())));
            }
            if (filter.withoutGroup()) {
                predicates.add(cb.not(cb.exists(activeMembership(root, query, cb, null))));
            }
            if (!filter.searchTokens().isEmpty()) {
                predicates.add(matchesSearch(root, cb, filter));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    // Every word must be in the search text, or the row is one of the accounts whose
    // name matched, by email or by account id: the view carries no names to search, and
    // some staff rows carry no email.
    private static Predicate matchesSearch(
            Root<CohortParticipantView> root, CriteriaBuilder cb, CohortParticipantFilter filter) {
        List<Predicate> words = new ArrayList<>();
        for (String token : filter.searchTokens()) {
            words.add(cb.like(root.get("searchText"), "%" + escapeLike(token) + "%", LIKE_ESCAPE));
        }
        List<Predicate> alternatives = new ArrayList<>();
        alternatives.add(cb.and(words.toArray(new Predicate[0])));
        if (filter.nameEmails() != null && !filter.nameEmails().isEmpty()) {
            alternatives.add(cb.lower(root.get("email")).in(filter.nameEmails()));
        }
        if (filter.nameUserIds() != null && !filter.nameUserIds().isEmpty()) {
            alternatives.add(root.get("userId").in(filter.nameUserIds()));
        }
        return alternatives.size() == 1 ? alternatives.get(0) : cb.or(alternatives.toArray(new Predicate[0]));
    }

    // Active memberships of the participant in an active group: the given one, or any when null.
    private static Subquery<Integer> activeMembership(
            Root<CohortParticipantView> root, CriteriaQuery<?> query, CriteriaBuilder cb, UUID groupId) {
        Subquery<Integer> membership = query.subquery(Integer.class);
        Root<CohortGroupMember> member = membership.from(CohortGroupMember.class);
        Join<CohortGroupMember, CohortGroup> group = member.join("cohortGroup");
        List<Predicate> conditions = new ArrayList<>();
        conditions.add(cb.equal(member.get("enrollment").get("id"), root.get("id")));
        conditions.add(cb.isTrue(member.get(ACTIVE)));
        conditions.add(cb.isTrue(group.get(ACTIVE)));
        conditions.add(cb.equal(group.get("courseCohort").get("id"), root.get("courseCohortId")));
        if (groupId != null) {
            conditions.add(cb.equal(group.get("id"), groupId));
        }
        return membership.select(cb.literal(1)).where(conditions.toArray(new Predicate[0]));
    }

    private static String escapeLike(String token) {
        return token.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
