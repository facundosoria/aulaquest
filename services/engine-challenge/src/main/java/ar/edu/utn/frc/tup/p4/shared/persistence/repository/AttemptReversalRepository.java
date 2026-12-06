package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reversal requests recorded for already settled Motor attempts. */
public interface AttemptReversalRepository extends JpaRepository<AttemptReversalEntity, UUID> {

    /**
     * Reports whether the attempt already has a non-rejected reversal.
     *
     * @param attemptId Motor attempt identifier
     * @param statuses outcomes that block a new reversal
     * @return true when a pending or applied reversal already exists
     */
    boolean existsByAttemptIdAndStatusIn(UUID attemptId, Collection<AttemptReversalStatus> statuses);

    /**
     * Returns reversals for a batch of attempts with a single query.
     *
     * @param attemptIds Motor attempt identifiers
     * @return recorded reversals, if any
     */
    List<AttemptReversalEntity> findByAttemptIdIn(Collection<UUID> attemptIds);

    /**
     * Loads one reversal under a write lock to settle its outcome.
     *
     * @param eventId CHALLENGE_REVERSED event identifier
     * @return the locked row, when it still exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM AttemptReversalEntity r WHERE r.eventId = :eventId")
    Optional<AttemptReversalEntity> findByIdForUpdate(@Param("eventId") UUID eventId);

    /**
     * Finds the latest reversal recorded for an attempt.
     *
     * @param attemptId Motor attempt identifier
     * @return the newest recorded reversal, if any
     */
    Optional<AttemptReversalEntity> findFirstByAttemptIdOrderByRequestedAtDesc(UUID attemptId);
}
