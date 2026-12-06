package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingPublicationRejectedException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPlanAiRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSchemaRepair;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reconciles plan runs whose only pending work is an external operation which already ended.
 *
 * <p>A run that hands one item to the shared inference ledger keeps a null scan hint, so the
 * ordinary scheduler never selects it again: only the ledger callback can close it. When that
 * callback records a permanent outcome, or never arrives, nothing else would ever move the run and
 * the attempt would stay pending forever. This pass reads the durable ledger and closes each case
 * with the coordinator: an accepted component advances the tiers, and a failed, cancelled, missing
 * or expired operation sends the run to a teacher instead of a zero.
 *
 * <p>It is bounded and it gives up: an operation that never reaches a terminal state inside the
 * configured window ends in review, and it is never re-dispatched here. Every decision reuses the
 * coordinator's locks and idempotent transitions, so two replicas or the callback path may run it
 * concurrently without changing the result.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition", "PMD.CyclomaticComplexity", "PMD.GodClass"})
public class GradingPlanExternalRecovery {

    /** Smallest accepted bounded batch. */
    private static final int MINIMUM_BATCH_SIZE = 1;

    /** Review causes of an AI item that can wait in the background instead of going to a teacher. */
    private static final Set<GradingPlanRunService.ReviewReason> BACKGROUND_REASONS = Set.of(
            GradingPlanRunService.ReviewReason.INFERENCE_TIMEOUT, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE,
            GradingPlanRunService.ReviewReason.INFERENCE_FAILED, GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED,
            GradingPlanRunService.ReviewReason.BUDGET_EXHAUSTED);

    /** Outcome codes that always need a teacher, whatever the cause says. */
    private static final Set<String> TEACHER_ONLY_OUTCOMES = Set.of("REQUEST_TOO_LARGE", "PEER_CANCELLED",
            "AI_UNAVAILABLE_MANUAL");

    /** Outcome code of a peer that has no budget left to grade; waiting in the background cannot make it faster. */
    private static final String BUDGET_EXHAUSTED_OUTCOME = "BUDGET_EXHAUSTED";

    /** Durable runs with a null scan hint. */
    private final GradingPlanRunJpaRepository runs;
    /** Persisted item states of one run. */
    private final GradingPlanRunItemJpaRepository items;
    /** Shared ledger outcomes, never a provider call. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Original operation acceptance, with its own safety preparation. */
    private final GradingPlanLlmAcceptanceService components;
    /** A rejection that can change on the next call is retried before the run goes to review. */
    private final GradingInferenceRetryService retries;
    /** Locks, transitions and the review cause of the run. */
    private final GradingPlanRunService coordinator;
    /** Shared time source. */
    private final Clock clock;
    /** An uncertain attempt is sent again under a new identity instead of waiting for the whole window. */
    private final GradingInferenceResendService resends;
    /** When an uncertain attempt is sent again, when an AI item stops holding the grade back and when it is retried. */
    private final GradingPlanAiRecoveryProperties aiRecovery;

    /**
     * Reconciles one bounded page of runs, isolating each one.
     * @param batch maximum runs per pass
     * @param grace minimum age before an outstanding operation is inspected
     * @param window maximum age of an outstanding operation before the run goes to review
     * @return number of operations resolved now
     */
    public int reconcile(int batch, Duration grace, Duration window) {
        if (batch < MINIMUM_BATCH_SIZE) {
            throw new IllegalArgumentException("Plan external recovery batch size must be positive");
        }
        requireNotNegative(grace, "grace");
        requirePositive(window, "window");
        Instant now = clock.instant();
        int resolved = 0;
        for (UUID runId : runs.findWaitingExternal(now, now.minus(grace), PageRequest.of(0, batch))) {
            try {
                resolved += resolve(runId, now, grace, window);
            } catch (RuntimeException failure) {
                log.warn("GRADING_PLAN_EXTERNAL_RECOVERY_DEFERRED runId={} ({}: {})", runId,
                        failure.getClass().getSimpleName(), failure.getMessage());
            }
        }
        return resolved;
    }

    /**
     * Resolves the outstanding operations of one run.
     * @param runId original run
     * @param now reconciliation instant
     * @param grace minimum age before inspection
     * @param window maximum external age
     * @return number of operations resolved now
     */
    private int resolve(UUID runId, Instant now, Duration grace, Duration window) {
        int resolved = 0;
        for (GradingPlanRunItemEntity item : items.findAllByRunIdOrderByItemId(runId)) {
            if (item.getState() != GradingPlanItemResult.State.WAITING_EXTERNAL) {
                continue;
            }
            try {
                resolved += resolveItem(item.getId(), now, grace, window) ? 1 : 0;
            } catch (RuntimeException failure) {
                log.warn("GRADING_PLAN_EXTERNAL_ITEM_DEFERRED runId={} itemId={} ({}: {})", runId, item.getItemId(),
                        failure.getClass().getSimpleName(), failure.getMessage());
            }
        }
        return resolved;
    }

    /**
     * Applies the outcome the ledger already recorded for one operation.
     * @param operation original item operation
     * @param now reconciliation instant
     * @param grace minimum age before inspection
     * @param window maximum external age
     * @return true when the operation stopped waiting
     */
    private boolean resolveItem(UUID operation, Instant now, Duration grace, Duration window) {
        LlmGradingInferenceEntity inference = inferences.findById(operation).orElse(null);
        if (inference == null) {
            return components.reject(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        }
        if (youngerThan(inference, now, grace)) {
            return false;
        }
        return switch (inference.getState()) {
            case COMPLETED -> accept(operation, inference, now, window);
            case REJECTED -> tooOldForTheGrade(inference, now)
                    && fail(operation, inference, rejectionReason(inference), now)
                    || !retries.scheduleRetry(operation)
                    && fail(operation, inference, rejectionReason(inference), now);
            case CANCELLED -> components.reject(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
            case PREPARED, NOT_DISPATCHED -> (tooOldForTheGrade(inference, now)
                    || outstandingExpired(inference, now, window))
                    && fail(operation, inference, GradingPlanRunService.ReviewReason.INFERENCE_TIMEOUT, now);
            case DISPATCHING, UNKNOWN -> tooOldForTheGrade(inference, now)
                    ? fail(operation, inference, GradingPlanRunService.ReviewReason.INFERENCE_TIMEOUT, now)
                    : !resentInsteadOfWaiting(operation, inference, now)
                    && outstandingExpired(inference, now, window)
                    && fail(operation, inference, GradingPlanRunService.ReviewReason.INFERENCE_TIMEOUT, now);
        };
    }

    private static GradingPlanRunService.ReviewReason rejectionReason(LlmGradingInferenceEntity inference) {
        return BUDGET_EXHAUSTED_OUTCOME.equals(inference.getOutcomeCode())
                ? GradingPlanRunService.ReviewReason.BUDGET_EXHAUSTED
                : GradingPlanRunService.ReviewReason.ofRejectedInference(inference.getOutcomeCode());
    }

    /**
     * Whether the AI item has held the grade back for longer than the provisional window, or the peer has no budget
     * to grade it at all, so the grade must go out without it now.
     * @param inference retained ledger row
     * @param now reconciliation instant
     * @return true when the item should stop holding the grade back
     */
    private boolean tooOldForTheGrade(LlmGradingInferenceEntity inference, Instant now) {
        if (BUDGET_EXHAUSTED_OUTCOME.equals(inference.getOutcomeCode())) {
            return true;
        }
        Instant created = inference.getCreatedAt();
        return created != null && created.plus(aiRecovery.provisionalAfter()).isBefore(now);
    }

    /**
     * Ends an AI item that cannot be accepted: it waits in the background and the grade goes out as provisional
     * while a retry is still ahead, and only otherwise does a teacher decide.
     * @param operation original item operation
     * @param inference retained ledger row
     * @param reason review cause when no background retry is left
     * @param now reconciliation instant
     * @return true when the item stopped waiting for the external operation
     */
    private boolean fail(UUID operation, LlmGradingInferenceEntity inference,
            GradingPlanRunService.ReviewReason reason, Instant now) {
        if (BACKGROUND_REASONS.contains(reason) && !teacherOnly(inference)) {
            Optional<Instant> next = nextBackgroundRetry(operation, inference, now);
            if (next.isPresent()) {
                return components.awaitAi(operation, next.orElseThrow());
            }
        }
        return components.reject(operation, reason);
    }

    private static boolean teacherOnly(LlmGradingInferenceEntity inference) {
        String outcome = inference.getOutcomeCode();
        return outcome != null && TEACHER_ONLY_OUTCOMES.contains(outcome);
    }

    private Optional<Instant> nextBackgroundRetry(UUID operation, LlmGradingInferenceEntity inference, Instant now) {
        Instant delivered = items.findDeliveredAt(operation).orElse(inference.getCreatedAt());
        return delivered == null ? Optional.empty() : aiRecovery.nextBackgroundAfter(delivered, now);
    }

    /**
     * Sends an uncertain attempt again once it is older than the resend age. An operation the peer holds by policy
     * is never resent: its limit is the hold the peer reported.
     * @param operation original item operation
     * @param inference retained ledger row
     * @param now reconciliation instant
     * @return true when another attempt was prepared and the item keeps waiting for it
     */
    private boolean resentInsteadOfWaiting(UUID operation, LlmGradingInferenceEntity inference, Instant now) {
        if (heldByPolicy(inference)) {
            return false;
        }
        Instant started = inference.currentAttemptStartedAt();
        return started != null && !started.plus(aiRecovery.resendAfter()).isAfter(now)
                && resends.resend(operation, now);
    }

    private static boolean heldByPolicy(LlmGradingInferenceEntity inference) {
        return inference.getState() == GradingInferenceState.UNKNOWN && inference.getAiWaitReason() != null
                && inference.getAiHoldUntil() != null;
    }

    /**
     * Accepts a completed component; one our side cannot accept before the window closes goes to review.
     * @param operation original item operation
     * @param inference retained ledger row
     * @param now reconciliation instant
     * @param window maximum external age
     * @return true when the operation stopped waiting
     */
    private boolean accept(UUID operation, LlmGradingInferenceEntity inference, Instant now, Duration window) {
        try {
            return components.accept(operation);
        } catch (GradingPublicationRejectedException rejected) {
            // The verdict is deterministic over an immutable output: waiting for the window cannot change it.
            log.warn("GRADING_PLAN_EXTERNAL_PUBLICATION_REJECTED operationId={}", operation);
            // The same bytes cannot pass, but a corrected answer can: the grading is sent again with the violation.
            return !retries.retryAfterCompleted(operation, "FEEDBACK_REJECTED",
                    GradingSchemaRepair.reviewNote(rejected.getViolation()))
                    && fail(operation, inference, GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED, now);
        } catch (GradingReviewFailedException failed) {
            // The independent review failed for good and the peer replays that failure: waiting cannot change it.
            log.warn("GRADING_PLAN_EXTERNAL_REVIEW_FAILED operationId={} cause={}", operation, failed.getMessage());
            // A failed review is a failure of the review call, not of the grading: the grading is sent again.
            return !retries.retryAfterCompleted(operation, "REVIEW_FAILED", null)
                    && fail(operation, inference, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE, now);
        } catch (RuntimeException failure) {
            if (!expired(inference, now, window)) {
                throw failure;
            }
            log.warn("GRADING_PLAN_EXTERNAL_ACCEPT_EXPIRED operationId={} ({}: {})", operation,
                    failure.getClass().getSimpleName(), failure.getMessage());
            return components.reject(operation, GradingPlanRunService.ReviewReason.TECHNICAL_FAILURE);
        }
    }

    private static boolean youngerThan(LlmGradingInferenceEntity inference, Instant now, Duration grace) {
        Instant started = inference.currentAttemptStartedAt();
        return started != null && started.plus(grace).isAfter(now);
    }

    /**
     * Tells whether an operation still without a result must go to review. An operation the peer holds by policy
     * (teacher key unavailable, function off) is not late: its limit is {@code ai_hold_until}, not the window.
     * @param inference retained ledger row
     * @param now reconciliation instant
     * @param window maximum external age of an operation not held by policy
     * @return true when the operation ran out of time
     */
    private static boolean outstandingExpired(LlmGradingInferenceEntity inference, Instant now, Duration window) {
        if (heldByPolicy(inference)) {
            return inference.getAiHoldUntil().isBefore(now);
        }
        return expired(inference, now, window);
    }

    private static boolean expired(LlmGradingInferenceEntity inference, Instant now, Duration window) {
        Instant started = inference.currentAttemptStartedAt();
        return started != null && started.plus(window).isBefore(now);
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("Plan external recovery " + name + " must be positive");
        }
    }

    private static void requireNotNegative(Duration value, String name) {
        if (value == null || value.isNegative()) {
            throw new IllegalArgumentException("Plan external recovery " + name + " must not be negative");
        }
    }
}
