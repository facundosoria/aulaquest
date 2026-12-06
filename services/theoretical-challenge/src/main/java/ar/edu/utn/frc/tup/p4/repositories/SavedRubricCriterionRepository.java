package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SavedRubricCriterionEntity;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/**
 * D24 T-R4 - Los criterios de cada version de rubrica guardada.
 */
@Repository
public interface SavedRubricCriterionRepository extends NoDeleteRepository<SavedRubricCriterionEntity, Long> {

    /**
     * Los criterios vivos de varias versiones de rubrica en una sola consulta, en orden.
     *
     * @param savedRubricVersionIds las versiones
     * @return sus criterios, por version y por lugar
     */
    List<SavedRubricCriterionEntity>
        findAllBySavedRubricVersionIdInAndDeletedAtIsNullOrderBySavedRubricVersionIdAscPositionAsc(
            Collection<Long> savedRubricVersionIds);
}
