package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence of the practical rubric breakdown reported with each correction. */
public interface AttemptCriterionScoreRepository
        extends JpaRepository<AttemptCriterionScoreEntity, UUID> {

    /**
     * Checks whether an attempt already has a stored breakdown.
     *
     * @param attemptId attempt identifier
     * @return true when at least one criterion row exists for the attempt
     */
    boolean existsByAttemptId(UUID attemptId);

    /**
     * Lists the stored breakdown of an attempt ordered by criterion identifier.
     *
     * @param attemptId attempt identifier
     * @return stored criteria, possibly empty, never null
     */
    List<AttemptCriterionScoreEntity> findByAttemptIdOrderByCriterionId(UUID attemptId);
}
