package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.InlineItemVerdictEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * JPA repository of {@link InlineItemVerdictEntity}.
 */
public interface InlineItemVerdictJpaRepository extends JpaRepository<InlineItemVerdictEntity, UUID> {

    /**
     * Lists the verdicts of an attempt.
     * @param attemptId the attempt id
     * @return its verdicts, in no particular order
     */
    List<InlineItemVerdictEntity> findAllByAttemptId(String attemptId);
}
