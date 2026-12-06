package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorEvidenceSelection;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

/** Durable tutor request evidence owned exclusively by practical challenge. */
public interface TutorInteractionRepository extends JpaRepository<TutorInteractionEntity, UUID> {
    /**
     * Serializes execution and recovery of this logical question across replicas.
     * @param id stable upstream key
     * @return the locked interaction
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from TutorInteractionEntity i where i.id = :id")
    Optional<TutorInteractionEntity> findByIdForUpdate(UUID id);

    /**
     * Waits for an active exchange before reservation takes the attempt lock.
     * @param attemptId owning attempt
     * @param outcome unresolved outcome
     * @return a pending reservation if execution has not finalized it
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from TutorInteractionEntity i where i.context.attemptId = :attemptId and i.outcome = :outcome")
    Optional<TutorInteractionEntity> findPendingForUpdate(String attemptId, TutorInteractionOutcome outcome);

    /**
     * Resolves a cursor within its authorized attempt.
     * @param id cursor identifier
     * @param attemptId authorized attempt
     * @return matching evidence only
     */
    Optional<TutorInteractionEntity> findByIdAndContextAttemptId(UUID id, String attemptId);

    /**
     * Reads the first bounded evidence page.
     * @param attemptId authorized attempt
     * @param pageable bounded size
     * @return ordered evidence
     */
    @Query("select i from TutorInteractionEntity i where i.context.attemptId = :attemptId "
            + "order by i.createdAt, i.id")
    Slice<TutorInteractionEntity> readFirstPage(String attemptId, Pageable pageable);

    /**
     * Reads after a stable timestamp/identifier position.
     * @param attemptId authorized attempt
     * @param createdAt cursor timestamp
     * @param id cursor identifier
     * @param pageable bounded size
     * @return ordered evidence
     */
    @Query("select i from TutorInteractionEntity i where i.context.attemptId = :attemptId "
            + "and (i.createdAt > :createdAt or (i.createdAt = :createdAt and i.id > :id)) "
            + "order by i.createdAt, i.id")
    Slice<TutorInteractionEntity> readNextPage(String attemptId, Instant createdAt, UUID id, Pageable pageable);

    /** Reads a chart-selected interval before limiting the result.
     * @param attemptId authorized attempt
     * @param window range, outcome and exclusive cursor position
     * @param pageable bounded page size
     * @return matching rows in reservation order
     */
    @Query("select i from TutorInteractionEntity i where i.context.attemptId = :attemptId "
            + "and i.createdAt >= :#{#window.selection.fromTs} and i.createdAt < :#{#window.selection.toTs} "
            + "and (:#{#window.selection.outcome == null} = true or i.outcome = :#{#window.selection.outcome}) "
            + "and (:#{#window.afterTs == null} = true or i.createdAt > :#{#window.afterTs} "
            + "or (i.createdAt = :#{#window.afterTs} and i.id > :#{#window.afterId})) order by i.createdAt, i.id")
    Slice<TutorInteractionEntity> readFilteredPage(String attemptId, MetadataWindow window, Pageable pageable);

    /** Combines exact metadata predicates with an exclusive keyset position.
     * @param selection exact range and outcome predicates
     * @param afterTs cursor timestamp, or null
     * @param afterId cursor identifier, or null
     */
    record MetadataWindow(TutorEvidenceSelection selection, Instant afterTs, UUID afterId) {
    }
    /**
     * Detects unresolved first turns while the owning attempt is locked.
     * @param attemptId owning attempt
     * @param outcome outcome to match
     * @return whether an unresolved interaction exists
     */
    boolean existsByContextAttemptIdAndOutcome(String attemptId, TutorInteractionOutcome outcome);

    /**
     * Reads evidence independently of the successful evaluator transcript.
     * @param attemptId owning attempt
     * @return questions and all local outcomes in reservation order
     */
    List<TutorInteractionEntity> findAllByContextAttemptIdOrderByCreatedAtAsc(String attemptId);
}
