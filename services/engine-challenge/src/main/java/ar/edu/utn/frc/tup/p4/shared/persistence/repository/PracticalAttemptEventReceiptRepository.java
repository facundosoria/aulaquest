package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Processed Tema 05 attempt events. */
public interface PracticalAttemptEventReceiptRepository
        extends JpaRepository<PracticalAttemptEventReceiptEntity, UUID> {

    /** Finds grades received before their corresponding submission.
     * @param attemptId Motor attempt identifier
     * @param processed whether the event has already been applied
     * @return pending corrections
     */
    List<PracticalAttemptEventReceiptEntity> findByAttemptIdAndProcessed(
            UUID attemptId, boolean processed);
}
