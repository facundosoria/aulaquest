package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * One durable correction run of the original pinned version and frozen submission. An attempt has one run of kind
 * {@link Kind#ORIGINAL}; a retest that scores the AI criteria again adds runs of kind {@link Kind#RETEST} that point
 * to the run they correct and are never published by themselves.
 */
@Entity
@Table(name = "grading_plan_runs", uniqueConstraints = {
        @UniqueConstraint(name = "uq_grading_plan_run_version", columnNames = {"run_id", "plan_version_id"})})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanRunEntity {
    /** Width of the stored kind. */
    private static final int RETEST_KIND_LENGTH = 8;
    /** Stable initial correction identity. */
    @Id @Column(name = "run_id", updatable = false) private UUID id;
    /** Attempt owner. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = GradingPlanLimits.RESOURCE_ID_LENGTH)
    private String attemptId;
    /** Exact original version. */
    @Column(name = "plan_version_id", nullable = false, updatable = false) private UUID planVersionId;
    /** Correlated frozen SUBMIT execution. */
    @Column(name = "execution_id", nullable = false, updatable = false) private UUID executionId;
    /** Frozen source SHA, never the current workspace head. */
    @Column(name = "submitted_sha", nullable = false, updatable = false, length = GradingPlanLimits.SUBMITTED_SHA_LENGTH)
    private String submittedSha;
    /** Internal processing state, not a Motor verdict. */
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = GradingPlanLimits.RUN_STATE_LENGTH) private State state;
    /** Durable scan hint; null means no automatic work currently scheduled. */
    @Column(name = "next_action_at") private Instant nextActionAt;
    /** Allocation instant. */
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    /** Why the whole run, not one item, needs a teacher; null while it does not. Never exposed on the wire. */
    @Column(name = "review_reason", length = GradingPlanLimits.RUN_STATE_LENGTH) private String reviewReason;
    /** Whether this is the original run of the attempt or a retest that scores its AI criteria again. */
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false, length = RETEST_KIND_LENGTH)
    private Kind kind = Kind.ORIGINAL;
    /** The original run a retest run corrects, null for the original run. */
    @Column(name = "corrects_run_id", updatable = false) private UUID correctsRunId;
    /** The re-correction whose sandbox facts a retest run scores against, null for the original run. */
    @Column(name = "retest_regrade_id", updatable = false) private UUID retestRegradeId;
    /** Mutation fencing in addition to the attempt/run locks. */
    @Version @Column(name = "lock_version", nullable = false) private long lockVersion;

    /**
     * Allocates the initial run from validated immutable provenance.
     * @param pin original attempt selection
     * @param execution correlated execution
     * @param sha frozen source
     * @param now allocation time
     */
    public GradingPlanRunEntity(GradingPlanAttemptPinEntity pin, UUID execution, String sha, Instant now) {
        id = UUID.randomUUID();
        attemptId = pin.getAttemptId();
        planVersionId = pin.getPlanVersionId();
        executionId = execution;
        submittedSha = sha;
        state = State.WAITING;
        createdAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        nextActionAt = createdAt;
    }

    /**
     * Allocates a run that scores the AI criteria of an attempt again after a retest. It keeps the plan version,
     * the execution and the frozen delivery of the run it corrects, so every identity the shared ledger checks is
     * the original one; only the sandbox facts differ, and they belong to the re-correction.
     * @param original the original run of the attempt
     * @param regradeId the re-correction whose sandbox facts the criteria are scored against
     * @param now allocation time
     * @return the new run, waiting for its criteria
     */
    public static GradingPlanRunEntity retestOf(GradingPlanRunEntity original, UUID regradeId, Instant now) {
        GradingPlanRunEntity run = new GradingPlanRunEntity();
        run.id = UUID.randomUUID();
        run.attemptId = original.attemptId;
        run.planVersionId = original.planVersionId;
        run.executionId = original.executionId;
        run.submittedSha = original.submittedSha;
        run.state = State.WAITING;
        run.createdAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        run.nextActionAt = run.createdAt;
        run.kind = Kind.RETEST;
        run.correctsRunId = original.id;
        run.retestRegradeId = regradeId;
        return run;
    }

    /**
     * Tells whether this run is a retest run.
     * @return true for a run that corrects another one
     */
    public boolean isRetest() {
        return kind == Kind.RETEST;
    }

    /**
     * Transitions state and scan hint together inside the caller's transaction.
     * @param next next internal state
     * @param due next durable action, or null while waiting on review/publication
     */
    public void transition(State next, Instant due) {
        state = next;
        nextActionAt = due;
    }

    /**
     * Stops automatic progression because of a cause of the run as a whole.
     * @param code trusted bounded reason code
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void requireReview(String code) {
        state = State.REVIEW_REQUIRED;
        nextActionAt = null;
        reviewReason = code;
    }

    /** What a run is for. */
    public enum Kind {
        /** The one run that grades the delivery the first time and may be published. */
        ORIGINAL,
        /** A run that scores the AI criteria again for a retest; its grade is only a proposal. */
        RETEST
    }

    /** Internal processing states; no academic failure is mapped to an infrastructure error. */
    public enum State {
        /** Work is not yet claimed. */
        WAITING,
        /** At least one item is in progress. */
        RUNNING,
        /** Automatic continuation requires review. */
        REVIEW_REQUIRED,
        /** All accepted scores exist, without academic publication yet. */
        READY_TO_PUBLISH,
        /** One global publication committed. */
        PUBLISHED,
        /** Teacher authority has superseded automatic work. */
        SUPERSEDED_BY_TEACHER,
        /** Explicit cancellation. */
        CANCELLED
    }
}
