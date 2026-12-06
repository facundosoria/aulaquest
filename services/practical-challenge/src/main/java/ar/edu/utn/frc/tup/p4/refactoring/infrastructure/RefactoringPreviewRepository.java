package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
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

/** Persistent lookups for refactoring editor previews. */
public interface RefactoringPreviewRepository extends JpaRepository<RefactoringPreviewEntity, UUID> {

    /**
     * Resolves a preview only within its challenge.
     * @param id preview identifier
     * @param challengeId owning challenge
     * @return matching preview
     */
    Optional<RefactoringPreviewEntity> findByIdAndChallengeId(UUID id, String challengeId);

    /**
     * Resolves a recorded sandbox execution.
     * @param executionId sandbox execution identifier
     * @return matching preview
     */
    Optional<RefactoringPreviewEntity> findBySandboxExecutionId(String executionId);

    /**
     * Reads expired executions in bounded batches.
     * @param status execution state
     * @param cutoff oldest allowed request timestamp
     * @param pageable batch bounds
     * @return expired preview runs
     */
    List<RefactoringPreviewEntity> findAllByStatusAndRequestedAtBefore(
            BaselineStatus status, Instant cutoff, Pageable pageable);

    /**
     * Reads pending executions that have an id, for lost-result recovery.
     * @param status execution state
     * @param pageable batch bounds
     * @return in-flight preview runs
     */
    List<RefactoringPreviewEntity> findAllByStatusAndSandboxExecutionIdIsNotNull(
            BaselineStatus status, Pageable pageable);

    /**
     * Claims the single allowed dispatch of a preview.
     * @param id preview identifier
     * @param status the state the preview must still be in
     * @param now claim time
     * @return 1 when this call claimed the dispatch, 0 otherwise
     */
    @Modifying
    @Transactional
    @Query("update RefactoringPreviewEntity p set p.dispatchStartedAt = :now, p.version = p.version + 1 "
            + "where p.id = :id and p.status = :status and p.dispatchStartedAt is null")
    int claimDispatch(@Param("id") UUID id, @Param("status") BaselineStatus status, @Param("now") Instant now);

    /**
     * Claims recovery no more often than the supplied interval.
     * @param id preview identifier
     * @param status the state the preview must still be in
     * @param cutoff the last recovery must be older than this
     * @param now claim time
     * @return 1 when this call claimed the recovery, 0 otherwise
     */
    @Modifying
    @Transactional
    @Query("update RefactoringPreviewEntity p set p.recoveryRequestedAt = :now, p.version = p.version + 1 "
            + "where p.id = :id and p.status = :status and p.sandboxExecutionId is not null "
            + "and (p.recoveryRequestedAt is null or p.recoveryRequestedAt < :cutoff)")
    int claimRecovery(@Param("id") UUID id, @Param("status") BaselineStatus status,
            @Param("cutoff") Instant cutoff, @Param("now") Instant now);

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
    @Query("update RefactoringPreviewEntity p set p.snapshotRepo = :repository, p.snapshotSha = :sha, "
            + "p.version = p.version + 1 where p.id = :id and p.status = :status "
            + "and ((p.snapshotRepo is null and p.snapshotSha is null) "
            + "or (p.snapshotRepo = :repository and p.snapshotSha = :sha))")
    int recordSnapshot(@Param("id") UUID id, @Param("status") BaselineStatus status,
            @Param("repository") String repository, @Param("sha") String sha);
}
