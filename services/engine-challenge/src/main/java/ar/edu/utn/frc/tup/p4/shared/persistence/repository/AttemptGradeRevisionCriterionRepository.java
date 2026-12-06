package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence of per-criterion and per-dimension breakdowns for grade revisions. */
public interface AttemptGradeRevisionCriterionRepository
        extends JpaRepository<AttemptGradeRevisionCriterionEntity, AttemptGradeRevisionCriterionId> {

    /**
     * Lists criterion rows for a grade revision ordered by criterion ID.
     *
     * @param revisionId grade revision identifier
     * @return stored criterion rows, never null
     */
    List<AttemptGradeRevisionCriterionEntity> findByRevisionIdOrderByCriterionIdAsc(UUID revisionId);
}
