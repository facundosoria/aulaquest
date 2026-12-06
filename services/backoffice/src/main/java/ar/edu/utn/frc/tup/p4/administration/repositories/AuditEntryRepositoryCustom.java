package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import org.springframework.data.jpa.domain.Specification;

/**
 * Custom queries for {@link AuditEntry} avoiding full counts or large reads.
 */
public interface AuditEntryRepositoryCustom {

    /**
     * Checks whether at least one entry matches at or beyond the offset.
     * @param specification organization-scoped filter predicate
     * @param offset zero-based row offset to probe with {@code LIMIT 1}
     * @return {@code true} when at least {@code offset + 1} matches exist
     */
    boolean existsAtOrBeyondOffset(Specification<AuditEntry> specification, int offset);
}
