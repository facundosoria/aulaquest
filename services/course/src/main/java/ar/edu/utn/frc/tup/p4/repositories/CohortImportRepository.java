package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence of course imports.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface CohortImportRepository extends JpaRepository<CohortImport, UUID> {

    /**
     * Finds an import by its identifier.
     * @param importId import identifier
     * @return the import when it exists
     */
    Optional<CohortImport> findByImportId(UUID importId);

    /**
     * Lists the imports of a cohort.
     * @param cohortId cohort identifier
     * @return imports, oldest first
     */
    List<CohortImport> findAllByCohortIdOrderByCreatedAtAsc(UUID cohortId);

    /**
     * Reads an import locking its row, so step updates of one import are serialized.
     * @param importId import identifier
     * @return the locked import when it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from CohortImport i where i.importId = :importId")
    Optional<CohortImport> findLockedByImportId(@Param("importId") UUID importId);

    /**
     * Imports ready for the creation worker: queued ones whose next attempt is due, and
     * creating ones whose worker lease expired.
     *
     * @param queued queued status
     * @param creating creating status
     * @param now current moment
     * @param maxAttempts attempts after which the import is not claimed anymore
     * @param page limit
     * @return import ids, oldest first
     */
    @Query("select i.importId from CohortImport i "
            + "where ((i.status = :queued and (i.nextAttemptAt is null or i.nextAttemptAt <= :now)) "
            + "or (i.status = :creating and i.lockedUntil < :now)) and i.attempts < :maxAttempts "
            + "order by i.createdAt")
    List<UUID> findClaimable(@Param("queued") String queued, @Param("creating") String creating,
            @Param("now") LocalDateTime now, @Param("maxAttempts") int maxAttempts, Pageable page);

    /**
     * Claims one import for a worker with an atomic update.
     *
     * @param importId import
     * @param creating creating status
     * @param queued queued status
     * @param worker worker id
     * @param until lease expiry
     * @param now current moment
     * @param maxAttempts attempts after which the import is not claimed anymore
     * @return 1 when this worker won it
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CohortImport i set i.status = :creating, i.lockedBy = :worker, "
            + "i.lockedUntil = :until, i.heartbeatAt = :now, i.attempts = i.attempts + 1 "
            + "where i.importId = :importId and ((i.status = :queued "
            + "and (i.nextAttemptAt is null or i.nextAttemptAt <= :now)) "
            + "or (i.status = :creating and i.lockedUntil < :now)) and i.attempts < :maxAttempts")
    int claim(@Param("importId") UUID importId, @Param("creating") String creating,
            @Param("queued") String queued, @Param("worker") String worker,
            @Param("until") LocalDateTime until, @Param("now") LocalDateTime now,
            @Param("maxAttempts") int maxAttempts);

    /**
     * Renews the lease of the creations this worker is running.
     *
     * @param creating creating status
     * @param worker worker id
     * @param importIds imports accepted by the worker's pool
     * @param until new lease expiry
     * @param now heartbeat moment
     * @return renewed rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CohortImport i set i.lockedUntil = :until, i.heartbeatAt = :now "
            + "where i.status = :creating and i.lockedBy = :worker and i.importId in :importIds")
    int heartbeat(@Param("creating") String creating, @Param("worker") String worker,
            @Param("importIds") Collection<UUID> importIds,
            @Param("until") LocalDateTime until, @Param("now") LocalDateTime now);

    /**
     * Returns a claimed import to the queue when the pool refuses it.
     *
     * @param importId import
     * @param creating creating status
     * @param queued queued status
     * @param worker worker that holds the claim
     * @return released rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CohortImport i set i.status = :queued, i.lockedBy = null, i.lockedUntil = null, "
            + "i.heartbeatAt = null, i.attempts = i.attempts - 1 where i.importId = :importId "
            + "and i.status = :creating and i.lockedBy = :worker and i.attempts > 0")
    int release(@Param("importId") UUID importId, @Param("creating") String creating,
            @Param("queued") String queued, @Param("worker") String worker);

    /**
     * Fails imports that exhausted their attempts while queued or after an expired lease, so a
     * worker killed mid-creation cannot be reclaimed forever.
     *
     * @param failed failed status
     * @param queued queued status
     * @param creating creating status
     * @param maxAttempts attempt ceiling
     * @param code stable error code
     * @param now current moment
     * @return failed rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CohortImport i set i.status = :failed, i.lockedBy = null, i.lockedUntil = null, "
            + "i.heartbeatAt = null, i.lastErrorCode = :code, i.violations = null, "
            + "i.nextAttemptAt = null, i.updatedAt = :moment where i.attempts >= :maxAttempts "
            + "and (i.status = :queuedStatus or (i.status = :creatingStatus and i.lockedUntil < :moment))")
    int failExhausted(@Param("failed") String failed, @Param("queuedStatus") String queued,
            @Param("creatingStatus") String creating, @Param("maxAttempts") int maxAttempts,
            @Param("code") String code, @Param("moment") LocalDateTime now);
}
