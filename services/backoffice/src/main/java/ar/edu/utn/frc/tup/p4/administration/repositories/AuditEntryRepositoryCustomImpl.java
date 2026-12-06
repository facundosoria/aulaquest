package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;

import java.util.Objects;
import java.util.UUID;

/** JPA Criteria implementation of {@link AuditEntryRepositoryCustom}. */
@RequiredArgsConstructor
public class AuditEntryRepositoryCustomImpl implements AuditEntryRepositoryCustom {

    /** Primary entity manager bound to the active persistence context. */
    private final EntityManager entityManager;

    /** {@inheritDoc} */
    @Override
    public boolean existsAtOrBeyondOffset(Specification<AuditEntry> specification, int offset) {
        Objects.requireNonNull(specification, "Audit probe requires a specification");
        if (offset < 0) {
            throw new IllegalArgumentException("Audit probe offset must not be negative");
        }
        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<UUID> query = builder.createQuery(UUID.class);
        Root<AuditEntry> root = query.from(AuditEntry.class);
        query.select(root.get("id"));
        Predicate predicate = specification.toPredicate(root, query, builder);
        if (predicate != null) {
            query.where(predicate);
        }
        return !entityManager.createQuery(query)
                .setFirstResult(offset)
                .setMaxResults(1)
                .getResultList()
                .isEmpty();
    }
}
