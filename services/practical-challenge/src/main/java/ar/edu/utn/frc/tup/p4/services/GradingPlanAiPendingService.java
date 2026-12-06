package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.authz.OrganizationJobContext;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingPublicationRejectedException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPlanAiRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSchemaRepair;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Drives the AI criteria that wait in the background after a provisional grade was published.
 *
 * <p>Each due item is handled on its own, in the organization of its own attempt, so a failure of one never stops
 * the others and no row is touched on behalf of another organization. The visit of an item does one of these things:
 * a teacher correction ends it for good; an answer that arrived is accepted through the ordinary acceptance, which
 * rectifies a grade that was already published; an attempt that is still young keeps its time; and a failed attempt
 * is sent again under a new identity at the next absolute offset of the submission. The retry of the last offset is
 * the final one: when it also fails, the item waits for the teacher and the grade stays provisional.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException", "PMD.AvoidLiteralsInIfCondition",
        "PMD.SimplifyBooleanReturns"})
public class GradingPlanAiPendingService {

    /** States in which the current attempt may still produce an answer. */
    private static final Set<GradingInferenceState> IN_FLIGHT = Set.of(GradingInferenceState.PREPARED,
            GradingInferenceState.NOT_DISPATCHED, GradingInferenceState.DISPATCHING, GradingInferenceState.UNKNOWN);

    /** Persisted item states and delivery instants. */
    private final GradingPlanRunItemJpaRepository items;
    /** Shared ledger rows. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** A teacher correction ends the background work. */
    private final TeacherCorrectionJpaRepository teacherCorrections;
    /** Organization of the attempt of each row. */
    private final AttemptJpaRepository attempts;
    /** Same access rule as the other teacher-only actions on an attempt, which also fixes its organization. */
    private final AttemptReadAccessPolicy accessPolicy;
    /** Acceptance of an answer, with its own safety preparation, and the parking of an item. */
    private final GradingPlanLlmAcceptanceService components;
    /** Transitions of the item and its run under the run lock. */
    private final GradingPlanRunService coordinator;
    /** Prepares the next attempt outside the short ladder. */
    private final GradingInferenceRetryService retries;
    /** Cancels an uncertain attempt before it is sent again. */
    private final GradingInferenceResendService resends;
    /** Absolute retry offsets and the time an attempt is given to answer. */
    private final GradingPlanAiRecoveryProperties aiRecovery;
    /** Shared time source. */
    private final Clock clock;

    /**
     * Visits one bounded page of the AI items whose background step is due.
     * @param now due cutoff
     * @param batch maximum items per pass
     * @return number of items whose state moved now
     */
    public int tick(Instant now, int batch) {
        if (batch < 1) {
            throw new IllegalArgumentException("The AI pending batch size must be positive");
        }
        int moved = 0;
        for (UUID operation : items.findDueAiPending(now, PageRequest.of(0, batch))) {
            try {
                moved += inOrganizationOfItsAttempt(operation, now) ? 1 : 0;
            } catch (RuntimeException failure) {
                log.warn("GRADING_PLAN_AI_PENDING_DEFERRED operationId={} ({}: {})", operation,
                        failure.getClass().getSimpleName(), failure.getMessage());
            }
        }
        return moved;
    }

    /**
     * Asks that the AI items of an attempt be tried now: the ones that wait or sit in review become due at the next
     * pass and are sent again whatever their step was. The access is the one of the other teacher-only actions on
     * an attempt: the caller has to teach its course, and an attempt of another organization is not found.
     * @param attemptId attempt whose original run holds the items
     * @param callerId authenticated teacher
     * @return number of items scheduled
     * @throws AttemptNotFoundException when the attempt does not exist
     */
    public int retryNow(String attemptId, String callerId) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
        accessPolicy.authorizeAssignedTeacher(attempt, callerId);
        Instant now = clock.instant();
        int scheduled = 0;
        for (UUID operation : items.findRetryableAiOperations(attemptId)) {
            if (coordinator.scheduleAiStep(operation, now)) {
                scheduled++;
            }
        }
        log.info("GRADING_PLAN_AI_RETRY_REQUESTED attemptId={} scheduled={}", attemptId, scheduled);
        return scheduled;
    }

    /**
     * Opens the organization of the row's own attempt and visits the item inside it. A row whose organization
     * cannot be read is left alone: nothing is ever done on behalf of an organization the row does not name.
     * @param operation original item operation
     * @param now visit instant
     * @return true when the state of the item moved
     */
    private boolean inOrganizationOfItsAttempt(UUID operation, Instant now) {
        var row = inferences.findById(operation).orElse(null);
        if (row == null) {
            return coordinator.reviewPendingAi(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        }
        var organization = attempts.findById(row.getAttemptId()).map(AttemptEntity::getOrganizationId).orElse(null);
        if (organization == null) {
            log.warn("GRADING_PLAN_AI_PENDING_SKIPPED operationId={} reason=NO_ORGANIZATION", operation);
            return false;
        }
        var context = new OrganizationJobContext(organization, null, Set.of(operation),
                "ai-pending:" + operation + ":" + row.getAttemptNo());
        log.debug("GRADING_PLAN_AI_PENDING_VISIT organizationId={} key={}", context.organizationId(),
                context.idempotencyKey());
        return visit(context, row, now);
    }

    private boolean visit(OrganizationJobContext context, LlmGradingInferenceEntity row, Instant now) {
        UUID operation = context.resourceIds().iterator().next();
        if (teacherCorrections.existsByAttemptId(row.getAttemptId())) {
            return coordinator.cancelPendingAi(operation);
        }
        return switch (row.getState()) {
            case COMPLETED -> accept(operation, row, now);
            case CANCELLED -> coordinator.reviewPendingAi(operation,
                    GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
            case REJECTED, PREPARED, NOT_DISPATCHED, DISPATCHING, UNKNOWN -> followUp(operation, row, now);
        };
    }

    /**
     * Decides what a pending item does while its current attempt has no answer.
     * @param operation original item operation
     * @param row retained ledger row
     * @param now visit instant
     * @return true when the item was moved
     */
    private boolean followUp(UUID operation, LlmGradingInferenceEntity row, Instant now) {
        boolean forced = items.findStateByOperationId(operation)
                .filter(state -> state == ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State
                        .REVIEW_REQUIRED).isPresent();
        Instant started = row.currentAttemptStartedAt();
        if (!forced && IN_FLIGHT.contains(row.getState()) && started != null
                && started.plus(aiRecovery.provisionalAfter()).isAfter(now)) {
            // The attempt still has time to answer: look again when it runs out.
            return park(operation, started.plus(aiRecovery.provisionalAfter()));
        }
        Instant delivered = items.findDeliveredAt(operation).orElse(row.getCreatedAt());
        Optional<Instant> next = aiRecovery.nextBackgroundAfter(delivered, now);
        if (!forced && next.isEmpty() && started != null
                && !started.isBefore(delivered.plus(aiRecovery.backgroundDelays().getLast()))) {
            log.warn("GRADING_PLAN_AI_PENDING_EXHAUSTED operationId={}", operation);
            return coordinator.reviewPendingAi(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        }
        return sendAgain(operation, row, now, next.orElse(now.plus(aiRecovery.provisionalAfter())), forced);
    }

    /**
     * Sends the item again under a new identity and parks it until the given instant. An item that waits in review
     * because a teacher asked for the retry is first moved back to pending, and the send then bypasses the
     * automatic attempt bound; if that one attempt fails again the item goes back to review at its next visit,
     * because by then it is no longer forced and the last offset has passed.
     * @param operation original item operation
     * @param row retained ledger row
     * @param now visit instant
     * @param check instant of the next visit
     * @param teacherRequested true when the item sat in review and a teacher made it due
     * @return true when the item was moved
     */
    private boolean sendAgain(UUID operation, LlmGradingInferenceEntity row, Instant now, Instant check,
            boolean teacherRequested) {
        if (row.getState() == GradingInferenceState.UNKNOWN || row.getState() == GradingInferenceState.DISPATCHING) {
            resends.abandon(operation, now);
        }
        if (teacherRequested && !park(operation, check)) {
            return false;
        }
        if (retries.scheduleBackgroundRetry(operation, now, teacherRequested)) {
            return teacherRequested || park(operation, check);
        }
        return coordinator.reviewPendingAi(operation, GradingPlanRunService.ReviewReason.ofRejectedInference(
                row.getState() == GradingInferenceState.REJECTED ? row.getOutcomeCode() : "AI_UNAVAILABLE"));
    }

    /**
     * Accepts the answer of a pending item through the ordinary acceptance, which also rectifies a grade that was
     * already published. An answer that cannot be published is sent back to the model once more, inside the
     * background retries.
     * @param operation original item operation
     * @param row retained ledger row
     * @param now visit instant
     * @return true when the state of the item moved
     */
    private boolean accept(UUID operation, LlmGradingInferenceEntity row, Instant now) {
        try {
            // An item that waited in review takes the late answer like a pending one.
            components.awaitAi(operation, now);
            if (components.accept(operation)) {
                return true;
            }
            // Teacher authority won meanwhile: the answer is never applied.
            return coordinator.cancelPendingAi(operation);
        } catch (GradingPublicationRejectedException rejected) {
            log.warn("GRADING_PLAN_AI_PENDING_PUBLICATION_REJECTED operationId={}", operation);
            return resendAfterRejection(operation, row, now, "FEEDBACK_REJECTED",
                    GradingSchemaRepair.reviewNote(rejected.getViolation()),
                    GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED);
        } catch (GradingReviewFailedException failed) {
            log.warn("GRADING_PLAN_AI_PENDING_REVIEW_FAILED operationId={} cause={}", operation, failed.getMessage());
            return resendAfterRejection(operation, row, now, "REVIEW_FAILED", null,
                    GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        }
    }

    private boolean resendAfterRejection(UUID operation, LlmGradingInferenceEntity row, Instant now, String code,
            String note, GradingPlanRunService.ReviewReason finalReason) {
        Instant delivered = items.findDeliveredAt(operation).orElse(row.getCreatedAt());
        Instant check = aiRecovery.nextBackgroundAfter(delivered, now)
                .orElse(now.plus(aiRecovery.provisionalAfter()));
        if (retries.retryAfterCompleted(operation, code, note)
                || retries.scheduleBackgroundRetry(operation, now, false)) {
            return park(operation, check);
        }
        return coordinator.reviewPendingAi(operation, finalReason);
    }

    /**
     * Keeps the item pending until the given instant; an item a teacher or a publication already took away from
     * the automatic path is cancelled instead, so it never stays due.
     * @param operation original item operation
     * @param at next visit
     * @return true when the item was moved
     */
    private boolean park(UUID operation, Instant at) {
        return coordinator.awaitAi(operation, at) || coordinator.cancelPendingAi(operation);
    }
}
