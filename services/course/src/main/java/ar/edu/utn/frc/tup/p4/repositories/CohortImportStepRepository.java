package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortImportStep;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStepId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence of the expected steps of course imports.
 */
public interface CohortImportStepRepository extends JpaRepository<CohortImportStep, CohortImportStepId> {

    /**
     * Lists the steps of an import.
     * @param importId import identifier
     * @return the steps ordered by key
     */
    List<CohortImportStep> findAllByImportIdOrderByStepKey(UUID importId);

    /**
     * Lists the steps of several imports in one query.
     * @param importIds import identifiers
     * @return the steps ordered by key
     */
    List<CohortImportStep> findAllByImportIdInOrderByStepKey(Collection<UUID> importIds);
}
