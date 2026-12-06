package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Result snapshots of applied grade revisions and their publication. */
public interface AttemptResultPropagationRepository extends JpaRepository<AttemptResultPropagationEntity, UUID> {
    /** Result snapshots of an attempt in Motor revision order.
     * @param attemptId rectified attempt
     * @return snapshots ordered by result revision
     */
    List<AttemptResultPropagationEntity> findByAttemptIdOrderByResultRevisionAsc(UUID attemptId);

    /** Snapshots of one closure in one state, in Motor revision order.
     * @param closureEventId original closure event
     * @param status publication state
     * @return matching snapshots
     */
    List<AttemptResultPropagationEntity> findByClosureEventIdAndStatusOrderByResultRevisionAsc(
            UUID closureEventId, String status);

    /** Tells whether an Accounting answer was already applied to a snapshot.
     * @param outcomeEventId Accounting event identity
     * @return whether a snapshot records it
     */
    boolean existsByOutcomeEventId(UUID outcomeEventId);

    /** Counts snapshots in one publication state.
     * @param status publication state
     * @return matching snapshots
     */
    long countByStatus(String status);

    /** Finds the snapshot published under an event identity, Accounting's correlation.
     * @param eventId current publication identity
     * @return matching snapshot
     */
    Optional<AttemptResultPropagationEntity> findByEventId(UUID eventId);

    /** Locks a publication while applying its Accounting answer.
     * @param eventId current publication identity
     * @return matching snapshot
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM AttemptResultPropagationEntity p WHERE p.eventId = :eventId")
    Optional<AttemptResultPropagationEntity> findByEventIdForUpdate(@Param("eventId") UUID eventId);
}
