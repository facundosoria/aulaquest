package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPlanAiRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRetryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSchemaRepair;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Decides, once and under the row lock, whether a rejected plan inference is sent again instead of sending
 * its run to teacher review.
 *
 * <p>Only a rejection that can change between calls is retried: an answer the strict reader refused, one that
 * failed the response schema (the next call carries the violations as a repair instruction) and a
 * failure the provider reported. A safety verdict, a cancellation and a missing or erased input are
 * deterministic and keep going to review. A retry reuses the retained prompt bytes under a new wire
 * identity, so the peer runs it again instead of replaying the receipt it already holds, and it stays inside
 * the {@link GradingRetryProperties} budget. A teacher correction ends it, because that stops spending too.
 *
 * <p>Both places that used to end a rejected plan operation ask this service first, and they may do so at the
 * same time: the first one resets the row and the other one sees it no longer rejected, which counts as handled.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition"})
public class GradingInferenceRetryService {

    /** Outcome codes whose cause can differ on the next call. */
    private static final Set<String> RETRYABLE_CODES = Set.of("INVALID_RESPONSE", "PROVIDER_ERROR", "PEER_FAILED",
            "SCHEMA_INVALID", "OUTPUT_TRUNCATED", "OUTCOME_UNKNOWN", "REVIEW_FAILED", "FEEDBACK_REJECTED",
            "AI_UNAVAILABLE");

    /**
     * Item states in which a rejected inference may still be sent again; any other state means the item was
     * already decided (review, evaluated, cancelled) and sending the inference again would spend for nothing.
     * Compared by name so the set can include states that other changes add to the enum.
     */
    private static final Set<String> RETRYABLE_ITEM_STATES = Set.of("WAITING_EXTERNAL", "RETRY_WAIT", "AI_PENDING");

    /** Failure of a request above the documented maximum; sending the same bytes again cannot succeed. */
    static final String REQUEST_TOO_LARGE = "REQUEST_TOO_LARGE";

    /** Failure of an operation no AI could run; a teacher grades it, and sending it again cannot change that. */
    static final String AI_UNAVAILABLE_MANUAL = GradingPlanRunService.ReviewReason.AI_UNAVAILABLE_MANUAL;

    /** Shared ledger rows. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** A teacher correction stops any further spending. */
    private final TeacherCorrectionJpaRepository teacherCorrections;
    /** Attempt budget and waits. */
    private final GradingRetryProperties properties;
    /** Shared time source. */
    private final Clock clock;
    /** Plan item states, to never send again an item that is no longer waiting for its inference. */
    private final GradingPlanRunItemJpaRepository items;
    /** Bounded retry counters. */
    private final GradingAiMetrics metrics;
    /** Number of background retries a pending AI item is allowed after the short ladder. */
    private final GradingPlanAiRecoveryProperties aiRecovery;

    /**
     * Schedules another attempt of a rejected plan inference when the budget and the cause allow it.
     * @param inferenceId ledger identity, equal to the plan operation
     * @return true when the inference is waiting for, or already running, another attempt and must not be sent
     *         to review; false when it is final and the caller must end the operation
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean scheduleRetry(UUID inferenceId) {
        var row = inferences.findByIdForUpdate(inferenceId).orElse(null);
        if (row == null || row.getPlanOperationId() == null) {
            return false;
        }
        return retry(inferenceId, row);
    }

    /**
     * Rejects a completed attempt whose output could not be published and schedules another one, in a single
     * decision under the row lock. The attempt is only rejected while its item still waits for it: an item another
     * worker already evaluated, or a teacher already took over, keeps the stored result untouched.
     * @param inferenceId ledger identity, equal to the plan operation
     * @param code bounded rejection code, {@code REVIEW_FAILED} or {@code FEEDBACK_REJECTED}
     * @param repairNote sanitized instruction for the next attempt, or null
     * @return true when another attempt is waiting or the item no longer needs one; false when the budget is spent
     *         and the caller must end the operation
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean retryAfterCompleted(UUID inferenceId, String code, String repairNote) {
        var row = inferences.findByIdForUpdate(inferenceId).orElse(null);
        if (row == null || row.getPlanOperationId() == null) {
            return false;
        }
        if (row.getState() == GradingInferenceState.COMPLETED && itemStillWaits(inferenceId)
                && !teacherCorrections.existsByAttemptId(row.getAttemptId())) {
            row.rejectCompleted(code, repairNote, clock.instant());
        }
        return retry(inferenceId, row);
    }

    /**
     * Prepares another attempt of an AI item that waits in the background, outside the short ladder: the ladder
     * is already spent when an item becomes pending, so this send has its own bound, the number of background
     * delays. An uncertain attempt is abandoned first, and a cause that can never change keeps the item for a
     * teacher.
     *
     * <p>When a teacher asked for the retry the automatic bound does not apply, so one more attempt is allowed
     * whatever the attempts already spent; the other limits still do: a teacher correction, an erased payload, a
     * final correction and an oversized request stop it. An item that no AI could run ({@code AI_UNAVAILABLE_MANUAL})
     * is sent again on request, because the teacher may have configured a key since.
     * @param inferenceId ledger identity, equal to the plan operation
     * @param dueAt earliest instant of the next send
     * @param teacherRequested true when a teacher asked for this send, which bypasses the automatic attempt bound
     * @return true when another attempt is waiting to be sent; false when the item no longer waits, a teacher
     *         corrected the attempt, the input is gone, the cause is final or the background retries are spent
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean scheduleBackgroundRetry(UUID inferenceId, Instant dueAt, boolean teacherRequested) {
        var row = inferences.findByIdForUpdate(inferenceId).orElse(null);
        if (row == null || row.getPlanOperationId() == null || !itemStillWaits(inferenceId)
                || row.getPayloadErasedAt() != null || row.getCorrectionFinalizedAt() != null
                || teacherCorrections.existsByAttemptId(row.getAttemptId())
                || !teacherRequested
                && row.getAttemptNo() >= properties.maxAttempts() + aiRecovery.backgroundDelays().size()) {
            log.info("GRADING_INFERENCE_BACKGROUND_RETRY_SKIPPED inferenceId={}", inferenceId);
            return false;
        }
        Instant now = clock.instant();
        if (row.getState() == GradingInferenceState.UNKNOWN || row.getState() == GradingInferenceState.DISPATCHING) {
            row.abandonUncertain(now);
        }
        switch (row.getState()) {
            case REJECTED -> {
                if (REQUEST_TOO_LARGE.equals(row.getOutcomeCode())
                        || !teacherRequested && AI_UNAVAILABLE_MANUAL.equals(row.getOutcomeCode())) {
                    log.info("GRADING_INFERENCE_BACKGROUND_RETRY_SKIPPED inferenceId={} reason={}", inferenceId,
                            row.getOutcomeCode());
                    return false;
                }
                row.resetForRetry(now, dueAt);
            }
            case PREPARED, NOT_DISPATCHED -> row.rescheduleRecovery(GradingRecoveryAction.RETRY_DISPATCH, dueAt);
            default -> {
                return false;
            }
        }
        log.info("GRADING_INFERENCE_BACKGROUND_RETRY_SCHEDULED inferenceId={} attempt={} dueAt={} teacherRequested={}",
                inferenceId, row.getAttemptNo(), dueAt, teacherRequested);
        metrics.retried("BACKGROUND");
        return true;
    }

    private boolean retry(UUID inferenceId, LlmGradingInferenceEntity row) {
        if (row.getState() != GradingInferenceState.REJECTED) {
            // Another worker moved it after the caller read the state; the next pass decides on the real one.
            return row.getState() != GradingInferenceState.CANCELLED;
        }
        if (!itemStillWaits(inferenceId)) {
            log.info("GRADING_INFERENCE_RETRY_SKIPPED inferenceId={} reason=ITEM_NOT_WAITING", inferenceId);
            return false;
        }
        int failed = row.getAttemptNo();
        if (AI_UNAVAILABLE_MANUAL.equals(row.getOutcomeCode())) {
            log.info("GRADING_INFERENCE_RETRY_SKIPPED inferenceId={} reason={}", inferenceId, row.getOutcomeCode());
            return false;
        }
        if (row.getOutcomeCode() == null || !RETRYABLE_CODES.contains(row.getOutcomeCode())
                || !properties.canRetry(failed)
                || row.getPayloadErasedAt() != null || row.getCorrectionFinalizedAt() != null
                || teacherCorrections.existsByAttemptId(row.getAttemptId())) {
            log.info("GRADING_INFERENCE_RETRY_EXHAUSTED inferenceId={} attempt={} reason={}", inferenceId, failed,
                    row.getOutcomeCode());
            return false;
        }
        Instant now = clock.instant();
        var delay = properties.delayAfter(failed);
        String reason = row.getOutcomeCode();
        row.resetForRetry(now, now.plus(delay));
        log.info("GRADING_INFERENCE_RETRY_SCHEDULED inferenceId={} failedAttempt={} nextAttempt={} reason={} delay={}",
                inferenceId, failed, row.getAttemptNo(), reason, delay);
        metrics.retried(reason);
        if ("FEEDBACK_REJECTED".equals(reason)) {
            metrics.feedbackCorrected(GradingSchemaRepair.violationOf(row.getRepairNote()));
        }
        return true;
    }

    private boolean itemStillWaits(UUID operation) {
        return items.findStateByOperationId(operation)
                .map(state -> RETRYABLE_ITEM_STATES.contains(state.name()))
                .orElse(false);
    }
}
