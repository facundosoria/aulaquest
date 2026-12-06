package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeOutcomeReconciliationEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Verified Accounting life-outcome snapshots stored per attempt. */
public interface AttemptLifeOutcomeReconciliationRepository
        extends JpaRepository<AttemptLifeOutcomeReconciliationEntity, UUID> {

    /** Returns every reconciled snapshot of an attempt, highest outcome version first.
     * @param attemptId attempt identifier
     * @return reconciled snapshots, newest version first
     */
    List<AttemptLifeOutcomeReconciliationEntity> findByAttemptIdOrderByOutcomeVersionDesc(UUID attemptId);
}
