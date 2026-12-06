package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Database filter of the professor's chest list (US-12002 T06, name search
 * since US-14145, Taiga #14157). It does not order: the page request brings
 * the order, so the count query stays unsorted.
 */
public final class ChestListSpecification {

    private ChestListSpecification() {
    }

    /**
     * Scopes the list to the non-deleted chests of the organization and course
     * in the given statuses whose name contains the search, if any.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param statuses statuses to include
     * @param search name search, see {@link NameSearch}; null or blank
     *               filters nothing
     * @return specification for a paged repository query
     */
    public static Specification<ChestEntity> matching(UUID organizationId, String courseId,
                                                      Collection<ChestStatus> statuses, String search) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), organizationId));
            predicates.add(cb.equal(root.get("courseId"), courseId));
            predicates.add(cb.isFalse(root.get("deleted")));
            predicates.add(root.get("status").in(statuses));
            Predicate name = NameSearch.contains(cb, root.get("name"), search);
            if (name != null) {
                predicates.add(name);
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
