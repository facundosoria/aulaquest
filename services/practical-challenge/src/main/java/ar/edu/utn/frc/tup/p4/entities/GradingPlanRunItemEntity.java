package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One persisted item state and stable operation; a retry replaces its claim, never its identity. */
@Entity
@Table(name = "grading_plan_run_items", uniqueConstraints =
        @UniqueConstraint(name = "uq_grading_plan_run_item", columnNames = {"run_id", "item_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class GradingPlanRunItemEntity {
    /** Stable operation identity allocated before any work. */
    @Id @Column(name = "operation_id", updatable = false) private UUID id;
    /** Run ownership. */
    @Column(name = "run_id", nullable = false, updatable = false) private UUID runId;
    /** Version joins both the run and original item through composite FKs. */
    @Column(name = "plan_version_id", nullable = false, updatable = false) private UUID planVersionId;
    /** Original logical criterion. */
    @Column(name = "item_id", nullable = false, updatable = false, length = GradingPlanLimits.ITEM_ID_LENGTH) private String itemId;
    /** Processing state; there is deliberately no skipped-by-minimum state. */
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = GradingPlanLimits.ITEM_STATE_LENGTH)
    private GradingPlanItemResult.State state;
    /** Accepted measurement only; unresolved states always keep it null. */
    @Column(precision = GradingPlanLimits.SCORE_PRECISION, scale = GradingPlanLimits.SCORE_SCALE) private BigDecimal score;
    /** Fences stale workers and callbacks. */
    @Column(name = "claim_token") private UUID claimToken;
    /** Reclaims lost handoffs without allocating a second operation. */
    @Column(name = "claimed_until") private Instant claimedUntil;
    /** Persisted retry due time. */
    @Column(name = "next_action_at") private Instant nextActionAt;
    /** Safe review reason, never exception bodies or source code. */
    @Column(name = "reason", length = GradingPlanLimits.RUN_STATE_LENGTH) private String reason;
    /** What the criterion found, worded for the student; absent for a run measured before it was kept. */
    @Column(name = "student_evidence", length = GradingPlanLimits.EVIDENCE_LENGTH) private String studentEvidence;

    /**
     * Allocates required work, without dispatching it.
     * @param run original run
     * @param logicalId original item
     * @param now initial eligibility hint
     */
    public GradingPlanRunItemEntity(GradingPlanRunEntity run, String logicalId, Instant now) {
        id = UUID.randomUUID();
        runId = run.getId();
        planVersionId = run.getPlanVersionId();
        itemId = logicalId;
        state = GradingPlanItemResult.State.WAITING_TIER;
        nextActionAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }

    /**
     * Replaces a work lease without changing the retained operation identity.
     * @param token new fencing token
     * @param until expiry of this claim
     */
    public void claim(UUID token, Instant until) {
        state = GradingPlanItemResult.State.RUNNING;
        claimToken = token;
        claimedUntil = until.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        nextActionAt = claimedUntil;
    }

    /**
     * Records one accepted measurement only after the owning adapter's controls.
     * @param accepted accepted score
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void evaluate(BigDecimal accepted) {
        evaluate(accepted, null);
    }

    /**
     * Accepts a measurement together with what the criterion found.
     * @param accepted accepted score
     * @param evidence what was found, worded for the student, or null when there was nothing to report
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void evaluate(BigDecimal accepted, String evidence) {
        state = GradingPlanItemResult.State.EVALUATED;
        score = accepted;
        studentEvidence = evidence;
        clearClaim(null);
        reason = null;
    }

    /**
     * Takes the criterion out of the calculation because the submission gives it nothing to measure.
     * @param code trusted bounded cause
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void notApplicable(String code) {
        state = GradingPlanItemResult.State.NOT_APPLICABLE;
        score = null;
        clearClaim(null);
        reason = code;
    }

    /** Hands ownership to the durable private inference ledger. */
    public void waitForExternal() {
        state = GradingPlanItemResult.State.WAITING_EXTERNAL;
        clearClaim(null);
    }

    /**
     * Parks an AI item that could not be graded in time: the grade is published without it and the item is sent
     * again in the background at the given instant.
     * @param next next eligible background retry
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void awaitAi(Instant next) {
        state = GradingPlanItemResult.State.AI_PENDING;
        score = null;
        reason = null;
        clearClaim(next.truncatedTo(java.time.temporal.ChronoUnit.MICROS));
    }

    /**
     * Makes the background step of an AI item due at the given instant without changing its state, so a teacher
     * who asks to retry the AI now moves a pending item and one that waits in review alike.
     * @param at instant the item becomes due
     */
    public void scheduleAiStep(Instant at) {
        nextActionAt = at.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }

    /**
     * Preserves technical waiting instead of inventing zero.
     * @param due next eligible deterministic retry
     */
    public void retry(Instant due) {
        state = GradingPlanItemResult.State.RETRY_WAIT;
        clearClaim(due.truncatedTo(java.time.temporal.ChronoUnit.MICROS));
    }

    /** Ends the automatic work of the item because a teacher took the attempt over. */
    @SuppressWarnings("PMD.NullAssignment")
    public void cancel() {
        state = GradingPlanItemResult.State.CANCELLED;
        score = null;
        clearClaim(null);
    }

    /**
     * Stops automatic progression for an explicit safe review cause.
     * @param code trusted reason code
     */
    public void review(String code) {
        state = GradingPlanItemResult.State.REVIEW_REQUIRED;
        clearClaim(null);
        reason = code;
    }

    @SuppressWarnings("PMD.NullAssignment")
    private void clearClaim(Instant due) {
        claimToken = null;
        claimedUntil = null;
        nextActionAt = due;
    }

    /**
     * Projects only the mathematical state; no claim/private evidence is exposed.
     * @return accepted state for pure policy evaluation
     */
    public GradingPlanItemResult result() {
        return new GradingPlanItemResult(itemId, state, score);
    }
}
