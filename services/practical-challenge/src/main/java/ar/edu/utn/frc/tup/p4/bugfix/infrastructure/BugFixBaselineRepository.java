package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Runs of the hidden tests against the original code of bug-fixing challenges.
 */
public interface BugFixBaselineRepository extends JpaRepository<BugFixBaselineEntity, UUID> {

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
    @Query("update BugFixBaselineEntity b set b.dispatchStartedAt = :now, b.version = b.version + 1 "
            + "where b.id = :id and b.status = :status and b.sandboxExecutionId is null "
            + "and b.dispatchStartedAt is null")
    int claimDispatch(@Param("id") UUID id, @Param("status") BaselineStatus status, @Param("now") java.time.Instant now);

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
    @Query("update BugFixBaselineEntity b set b.recoveryRequestedAt = :now, b.version = b.version + 1 "
            + "where b.id = :id and b.status = :status and b.sandboxExecutionId is not null "
            + "and (b.recoveryRequestedAt is null or b.recoveryRequestedAt < :cutoff)")
    int claimRecovery(@Param("id") UUID id, @Param("status") BaselineStatus status,
            @Param("cutoff") java.time.Instant cutoff, @Param("now") java.time.Instant now);

    /**
     * The last run requested for a challenge.
     * @param challengeId the challenge
     * @return the run, empty when none was requested
     */
    Optional<BugFixBaselineEntity> findFirstByChallengeIdOrderByRequestedAtDesc(String challengeId);

    /**
     * The last run of a challenge in a state, for a tests commit.
     * @param challengeId the challenge
     * @param testsCommitSha the tests commit
     * @param status the state
     * @return the run, empty when there is none
     */
    Optional<BugFixBaselineEntity> findFirstByChallengeIdAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
            String challengeId, String testsCommitSha, BaselineStatus status);

    /**
     * The baseline for an exact template and tests snapshot.
     * @param challengeId the challenge
     * @param templateCommitSha the buggy source commit
     * @param testsCommitSha the hidden tests commit
     * @param status the state
     * @return the newest matching run
     */
    Optional<BugFixBaselineEntity> findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
            String challengeId, String templateCommitSha, String testsCommitSha, BaselineStatus status);

    /**
     * Pending baselines whose sandbox execution id was never persisted.
     * @param status pending state
     * @param requestedAt cutoff
     * @param challengeIds challenge ids
     * @param pageable page request
     * @return stale dispatches to retry
     */
    java.util.List<BugFixBaselineEntity> findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBeforeAndChallengeIdIn(
            BaselineStatus status, java.time.Instant requestedAt, java.util.Collection<String> challengeIds,
            Pageable pageable);

    /**
     * Pending sandbox executions for recovery when a completion event was lost.
     * @param status pending state
     * @param challengeIds bug-fixing challenge ids
     * @param pageable page request
     * @return in-flight baselines
     */
    java.util.List<BugFixBaselineEntity> findAllByStatusAndSandboxExecutionIdIsNotNullAndChallengeIdIn(
            BaselineStatus status, java.util.Collection<String> challengeIds, Pageable pageable);

    /**
     * The run the sandbox knows by an execution id.
     * @param sandboxExecutionId the sandbox execution id
     * @return the run, empty when the id is not a run of this kind
     */
    Optional<BugFixBaselineEntity> findBySandboxExecutionId(String sandboxExecutionId);
}
