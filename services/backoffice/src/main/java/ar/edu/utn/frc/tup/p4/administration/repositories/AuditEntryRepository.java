package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

/** Persistence and organization-scoped search boundary for audit entries. */
public interface AuditEntryRepository extends JpaRepository<AuditEntry, UUID>,
        JpaSpecificationExecutor<AuditEntry>, AuditEntryRepositoryCustom {

    /** Tests whether an originating service event has already been recorded.
     * @param source originating service
     * @param sourceEventId originating event identifier
     * @return whether the pair exists
     */
    boolean existsBySourceAndSourceEventId(String source, String sourceEventId);
}
