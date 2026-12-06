package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistent lookups for editor preview execution and recovery. */
public interface BugFixPreviewRepository extends JpaRepository<BugFixPreviewEntity, UUID> {

    /** Reads a bounded batch of dispatched pending previews.
     * @param status required preview state
     * @param pageable bounded oldest-first selection
     * @return previews whose execution can be recovered
     */
    List<BugFixPreviewEntity> findAllByStatusAndSandboxExecutionIdIsNotNull(
            BugFixPreviewStatus status, Pageable pageable);

    /**
     * Finds the execution belonging to one save action.
     * @param challengeId owning challenge
     * @param operationId save identifier
     * @return matching execution
     */
    Optional<BugFixPreviewEntity> findByChallengeIdAndSaveOperationId(String challengeId, String operationId);

    /**
     * Resolves a preview only within its challenge.
     * @param id preview identifier
     * @param challengeId owning challenge
     * @return matching preview
     */
    Optional<BugFixPreviewEntity> findByIdAndChallengeId(UUID id, String challengeId);

    /**
     * Resolves a recorded sandbox execution.
     * @param executionId sandbox execution identifier
     * @return matching preview
     */
    Optional<BugFixPreviewEntity> findBySandboxExecutionId(String executionId);

    /**
     * Reads expired executions in bounded batches.
     * @param status execution state
     * @param cutoff oldest allowed request timestamp
     * @param pageable batch bounds
     * @return expired preview runs
     */
    List<BugFixPreviewEntity> findAllByStatusAndRequestedAtBefore(
            BugFixPreviewStatus status, Instant cutoff, Pageable pageable);

    /**
     * Registers the pending snapshot in its own post-commit transaction.
     * @param id preview identifier
     * @param status the preview must still be pending
     * @param repository immutable snapshot repository
     * @param sha immutable snapshot commit
     * @return 1 when registered or confirmed, 0 otherwise
     */
    @Modifying
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Query("update BugFixPreviewEntity p set p.snapshotRepo = :repository, p.snapshotSha = :sha, "
            + "p.version = p.version + 1 where p.id = :id and p.status = :status "
            + "and ((p.snapshotRepo is null and p.snapshotSha is null) "
            + "or (p.snapshotRepo = :repository and p.snapshotSha = :sha))")
    int recordSnapshot(@Param("id") UUID id, @Param("status") BugFixPreviewStatus status,
            @Param("repository") String repository, @Param("sha") String sha);
}
