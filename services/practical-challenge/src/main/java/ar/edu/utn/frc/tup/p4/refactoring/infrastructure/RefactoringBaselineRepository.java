package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Runs of the hidden regression suite against the starter of refactoring
 * challenges.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RefactoringBaselineRepository extends JpaRepository<RefactoringBaselineEntity, UUID> {

    /**
     * Claims the initial dispatch once, even when the commit event is
     * delivered more than once.
     * @param id the run
     * @param status the state the run must still be in
     * @param now the claim time
     * @return 1 when this call claimed the dispatch, 0 when it was already claimed
     */
    @Modifying
    @Transactional
    @Query("update RefactoringBaselineEntity b set b.dispatchStartedAt = :now, b.version = b.version + 1 "
            + "where b.id = :id and b.status = :status and b.sandboxExecutionId is null "
            + "and b.dispatchStartedAt is null")
    int claimDispatch(@Param("id") UUID id, @Param("status") BaselineStatus status, @Param("now") Instant now);

    /**
     * Claims recovery no more often than the supplied interval.
     * @param id the run
     * @param status the state the run must still be in
     * @param cutoff the last recovery must be older than this
     * @param now the claim time
     * @return 1 when this call claimed the recovery, 0 otherwise
     */
    @Modifying
    @Transactional
    @Query("update RefactoringBaselineEntity b set b.recoveryRequestedAt = :now, b.version = b.version + 1 "
            + "where b.id = :id and b.status = :status and b.sandboxExecutionId is not null "
            + "and (b.recoveryRequestedAt is null or b.recoveryRequestedAt < :cutoff)")
    int claimRecovery(@Param("id") UUID id, @Param("status") BaselineStatus status,
            @Param("cutoff") Instant cutoff, @Param("now") Instant now);

    /**
     * The last run requested for a challenge.
     * @param challengeId the challenge
     * @return the run, empty when none was requested
     */
    Optional<RefactoringBaselineEntity> findFirstByChallengeIdOrderByRequestedAtDesc(String challengeId);

    /**
     * The baseline for an exact template and tests snapshot.
     * @param challengeId the challenge
     * @param templateCommitSha the starter commit
     * @param testsCommitSha the hidden tests commit
     * @param status the state
     * @return the newest matching run
     */
    Optional<RefactoringBaselineEntity>
            findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                    String challengeId, String templateCommitSha, String testsCommitSha, BaselineStatus status);

    /**
     * Every run in a state for an exact template and tests snapshot, newest first. A caller that has to match the
     * style checks of a rubric chooses among them.
     * @param challengeId the challenge
     * @param templateCommitSha the starter commit
     * @param testsCommitSha the hidden tests commit
     * @param status the state
     * @return the matching runs, newest first
     */
    List<RefactoringBaselineEntity>
            findAllByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                    String challengeId, String templateCommitSha, String testsCommitSha, BaselineStatus status);

    /**
     * The newest run for an exact template and tests snapshot, whatever its state.
     * @param challengeId the challenge
     * @param templateCommitSha the starter commit
     * @param testsCommitSha the hidden tests commit
     * @return the newest matching run
     */
    Optional<RefactoringBaselineEntity>
            findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                    String challengeId, String templateCommitSha, String testsCommitSha);

    /**
     * The baseline for a starter identity and tests snapshot, whatever its state.
     * @param challengeId the challenge
     * @param sourceHash the identity hash of the starter
     * @param testsCommitSha the hidden tests commit
     * @return the newest matching run
     */
    Optional<RefactoringBaselineEntity>
            findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                    String challengeId, String sourceHash, String testsCommitSha);

    /**
     * The newest ready baseline for a starter identity and tests snapshot.
     * @param challengeId the challenge
     * @param sourceHash the identity hash of the starter
     * @param testsCommitSha the hidden tests commit
     * @param status the state
     * @return the newest matching ready run
     */
    Optional<RefactoringBaselineEntity>
            findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                    String challengeId, String sourceHash, String testsCommitSha, BaselineStatus status);

    /**
     * The baseline for a starter identity, tests snapshot and rubric style checks, whatever its state.
     * @param challengeId the challenge
     * @param sourceHash the identity hash of the starter
     * @param testsCommitSha the hidden tests commit
     * @param styleChecks the stored style checks
     * @return the newest matching run
     */
    Optional<RefactoringBaselineEntity>
            findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksOrderByRequestedAtDesc(
                    String challengeId, String sourceHash, String testsCommitSha, String styleChecks);

    /**
     * The ready baseline for a starter identity, tests snapshot and rubric style checks.
     * @param challengeId the challenge
     * @param sourceHash the identity hash of the starter
     * @param testsCommitSha the hidden tests commit
     * @param styleChecks the stored style checks
     * @param status the state
     * @return the newest matching ready run
     */
    Optional<RefactoringBaselineEntity>
            findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                    String challengeId, String sourceHash, String testsCommitSha, String styleChecks,
                    BaselineStatus status);

    /**
     * Pending baselines whose sandbox execution id was never persisted.
     * @param status pending state
     * @param requestedAt cutoff
     * @param pageable page request
     * @return stale dispatches to retry
     */
    List<RefactoringBaselineEntity> findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBefore(
            BaselineStatus status, Instant requestedAt, Pageable pageable);

    /**
     * Pending sandbox executions for recovery when a completion event was lost.
     * @param status pending state
     * @param pageable page request
     * @return in-flight baselines
     */
    List<RefactoringBaselineEntity> findAllByStatusAndSandboxExecutionIdIsNotNull(
            BaselineStatus status, Pageable pageable);

    /**
     * The run the sandbox knows by an execution id.
     * @param sandboxExecutionId the sandbox execution id
     * @return the run, empty when the id is not a run of this kind
     */
    Optional<RefactoringBaselineEntity> findBySandboxExecutionId(String sandboxExecutionId);
}
