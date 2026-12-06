package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptAiEvaluationEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence of durable AI usage evaluation facts reported by Tema 05. */
public interface AttemptAiEvaluationRepository
        extends JpaRepository<AttemptAiEvaluationEntity, UUID> {

    /**
     * Lists every evaluation fact stored for an attempt.
     *
     * @param attemptId attempt identifier
     * @return stored facts, possibly empty
     */
    List<AttemptAiEvaluationEntity> findByAttemptId(UUID attemptId);

    /**
     * Lists every evaluation fact stored for an attempt in reception order.
     *
     * @param attemptId attempt identifier
     * @return stored facts oldest first, possibly empty
     */
    List<AttemptAiEvaluationEntity> findByAttemptIdOrderByReceivedAtAsc(UUID attemptId);
}
