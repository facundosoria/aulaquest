package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingPublicationRejectedException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceLimitsProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryHandler;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSchemaRepair;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireResponseReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * Executes the scheduled recovery action of one claimed inference.
 *
 * <p>An uncertain operation is only looked up, never re-dispatched. A confirmed non-dispatch
 * is retried with the same identity and the same retained prompt bytes. Without a configured
 * transport the claim is released for a later tick instead of being treated as failed.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class DefaultGradingRecoveryHandler implements GradingRecoveryHandler {

    /** Retained private state and the reconcile entry point. */
    private final LlmGradingInferenceStore store;
    /** Fenced claims and scheduling. */
    private final LlmGradingRecoveryService recovery;
    /** Peer transport; absent until the endpoint and credential exist. */
    private final ObjectProvider<LlmInferenceTransport> transport;
    /** Conservative mapping of peer answers. */
    private final GradingWireResponseReader responses;
    /** The poll wait grows with a quarter of the reservation age. */
    private static final long POLL_GROWTH_DIVISOR = 4;
    /** Approved delays. */
    private final GradingRecoveryProperties properties;
    /** Shared time source. */
    private final Clock clock;
    /** Safe initial publication, always outside a transaction holding execution locks. */
    private final LlmGradingFeedbackService feedback;
    /** Plan results remain private components, never legacy academic subtotals. */
    private final GradingPlanLlmAcceptanceService components;
    /** Sends a rejected plan inference again while its budget lasts, instead of ending the item. */
    private final GradingInferenceRetryService retries;
    /** Deadline and output bound requested in every dispatch, first or retried. */
    private final GradingInferenceLimitsProperties limits;

    @Override
    public void handle(LlmGradingRecoveryService.Claim claim) {
        LlmGradingInferenceStore.Snapshot snapshot = null;
        try {
            snapshot = store.find(claim.inferenceId());
            handleClaim(claim, snapshot);
        } catch (RuntimeException failure) {
            // Durable state decides the next call; uncertain work is never posted again.
            recovery.complete(claim, GradingRecoveryAction.RECONCILE,
                    clock.instant().plus(failureDelay(snapshot)));
            throw failure;
        }
    }

    /**
     * Espera luego de un fallo inesperado. Un lookup (GET) joven se vuelve a mirar pronto, porque leer
     * nunca inicia ni repite una inferencia. Publicar un resultado COMPLETED es idempotente, así que un
     * fallo transitorio (por ejemplo un 429) se reintenta con la misma ventana corta y, pasada la
     * ventana, vuelve a la cadencia lenta. Cualquier otro fallo mantiene la cadencia lenta, incluido el
     * del dispatch (POST), cuyo resultado puede ser incierto.
     * @param snapshot estado del ledger leído al empezar, null cuando falló la propia lectura
     * @return la espera antes de la siguiente acción programada
     */
    private java.time.Duration failureDelay(LlmGradingInferenceStore.Snapshot snapshot) {
        if (snapshot == null) {
            return properties.reconcileDelay();
        }
        if (snapshot.state() == GradingInferenceState.COMPLETED) {
            return pollDelay(snapshot.attemptStartedAt(), properties.reconcileDelay());
        }
        if (!isLookup(snapshot.state())) {
            return properties.reconcileDelay();
        }
        return pollDelay(snapshot.attemptStartedAt(), properties.reconcileDelay());
    }

    private static boolean isLookup(GradingInferenceState state) {
        return switch (state) {
            case COMPLETED, REJECTED, CANCELLED, PREPARED, NOT_DISPATCHED -> false;
            default -> true;
        };
    }

    private void handleClaim(LlmGradingRecoveryService.Claim claim, LlmGradingInferenceStore.Snapshot snapshot) {
        switch (snapshot.state()) {
            case COMPLETED -> publish(claim);
            case REJECTED -> rejected(claim, snapshot);
            case CANCELLED -> fail(claim, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
            case PREPARED, NOT_DISPATCHED -> retry(claim, snapshot);
            default -> reconcile(claim, snapshot);
        }
    }

    /**
     * Ends an operation whose outcome can never produce a component.
     *
     * <p>A plan-owned item sends its run to review, where a teacher decides; a legacy inference only
     * stops spending, because it has no plan item to advance. Either way the next action is cleared,
     * so the ledger never re-dispatches an operation the provider already rejected.
     * @param claim fenced ownership of the finished action
     * @param reason bounded review cause
     */
    private void fail(LlmGradingRecoveryService.Claim claim, GradingPlanRunService.ReviewReason reason) {
        if (store.isPlanOperation(claim.inferenceId())) {
            components.reject(claim.inferenceId(), reason);
        }
        recovery.complete(claim, GradingRecoveryAction.NONE, null);
    }

    /**
     * Handles a rejected inference: a plan operation whose cause can change is prepared for another attempt, which
     * releases this claim with its own reschedule; anything else ends the operation, named by its outcome code.
     * @param claim fenced ownership of the finished action
     * @param snapshot ledger state carrying the bounded outcome code
     */
    private void rejected(LlmGradingRecoveryService.Claim claim, LlmGradingInferenceStore.Snapshot snapshot) {
        if (store.isPlanOperation(claim.inferenceId()) && retries.scheduleRetry(claim.inferenceId())) {
            return;
        }
        fail(claim, GradingPlanRunService.ReviewReason.ofRejectedInference(snapshot.outcomeCode()));
    }

    private void publish(LlmGradingRecoveryService.Claim claim) {
        try {
            if (store.isPlanOperation(claim.inferenceId())) {
                components.accept(claim.inferenceId());
            } else {
                feedback.publishAutomatic(claim.inferenceId());
            }
        } catch (GradingPublicationRejectedException rejected) {
            // The safety verdict is deterministic over an immutable output: scheduling again cannot change it.
            log.warn("GRADING_PUBLICATION_SAFETY_REJECTED inferenceId={}", claim.inferenceId());
            // The same bytes cannot pass, but a corrected answer can: the grading is sent again with the violation.
            if (store.isPlanOperation(claim.inferenceId()) && retries.retryAfterCompleted(claim.inferenceId(),
                    "FEEDBACK_REJECTED", GradingSchemaRepair.reviewNote(rejected.getViolation()))) {
                return;
            }
            fail(claim, GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED);
            return;
        } catch (GradingReviewFailedException failed) {
            // The review operation finished with a failure the peer replays on every lookup: no grade without a review.
            log.warn("GRADING_PUBLICATION_REVIEW_FAILED inferenceId={} cause={}", claim.inferenceId(), failed.getMessage());
            // A failed review is a failure of the review call, not of the grading: the grading is sent again.
            if (store.isPlanOperation(claim.inferenceId())
                    && retries.retryAfterCompleted(claim.inferenceId(), "REVIEW_FAILED", null)) {
                return;
            }
            fail(claim, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
            return;
        }
        recovery.complete(claim, GradingRecoveryAction.NONE, null);
    }

    private void retry(LlmGradingRecoveryService.Claim claim, LlmGradingInferenceStore.Snapshot snapshot) {
        var peer = transport.getIfAvailable();
        if (peer == null) {
            release(claim);
            return;
        }
        UUID wireId = GradingWireRequest.wireInferenceId(claim.inferenceId(), store.attemptNo(claim.inferenceId()));
        String body = store.wireRequest(claim.inferenceId());
        if (body == null) {
            var prompt = snapshot.prompt().withRepairNote(snapshot.repairNote());
            var wire = GradingWireRequest.from(prompt, wireId, snapshot.request().submission().attemptId(),
                    limits.maxOutputTokens(), limits.timeoutMs());
            body = store.retainWireRequest(claim.inferenceId(), wire.toJson(), wire.bodySha256());
        }
        var dispatch = claimOf(claim.inferenceId()).orElse(null);
        if (dispatch == null) {
            recovery.complete(claim, GradingRecoveryAction.NONE, null);
            return;
        }
        var outcome = responses.read(snapshot.request(), wireId, GradingWireRequest.sha256(body),
                peer.post(snapshot.request().submission().courseCohortId(), wireId, body));
        var recorded = store.record(claim.inferenceId(), dispatch.token(), outcome);
        finish(claim, recorded, nextDelay(recorded, outcome, properties.retryDelay(), false));
    }

    /**
     * Claims the inference through the fence of its owner: a plan operation has no legacy academic
     * publication, and a legacy inference has no plan item to advance.
     * @param inferenceId retained inference identity
     * @return the committed dispatch claim, or empty when no new dispatch is permitted
     */
    private java.util.Optional<LlmGradingInferenceStore.DispatchClaim> claimOf(UUID inferenceId) {
        return store.isPlanOperation(inferenceId) ? store.claimPlanComponent(inferenceId) : store.claim(inferenceId);
    }

    private void reconcile(LlmGradingRecoveryService.Claim claim, LlmGradingInferenceStore.Snapshot snapshot) {
        var peer = transport.getIfAvailable();
        if (peer == null) {
            release(claim);
            return;
        }
        String body = store.wireRequest(claim.inferenceId());
        if (body == null) {
            throw new IllegalStateException("An uncertain inference has no retained wire request");
        }
        UUID wireId = GradingWireRequest.wireInferenceId(claim.inferenceId(), store.attemptNo(claim.inferenceId()));
        var outcome = responses.read(snapshot.request(), wireId, GradingWireRequest.sha256(body),
                peer.get(snapshot.request().submission().courseCohortId(), wireId));
        var recorded = store.recordReconciled(claim.inferenceId(), outcome);
        finish(claim, recorded, nextDelay(recorded, outcome, properties.reconcileDelay(), true));
    }

    /**
     * Picks the wait before the next lookup. An operation the peer accepted or still runs is only
     * pending, and reading it is side-effect free, so it is polled soon: the wait grows with the age
     * of the reservation (a quarter of it, never below {@code pollDelay} or above {@code pollMaxDelay})
     * and only while the reservation is younger than {@code pollWindow}. A lookup (GET) that stays
     * uncertain inside the window is polled the same way, because it can never start an inference. Every
     * other outcome, an uncertain answer to the dispatch (POST) and anything past the window keep the
     * slow cadence. Nothing here can trigger a new dispatch.
     * @param recorded ledger snapshot after the outcome was recorded
     * @param outcome what the peer answered
     * @param slowDelay delay used when the short cadence does not apply
     * @param lookup whether the answer came from a lookup (GET) instead of the dispatch (POST)
     * @return the wait before the next scheduled action
     */
    private java.time.Duration nextDelay(LlmGradingInferenceStore.Snapshot recorded,
            GradingInferencePort.Outcome outcome, java.time.Duration slowDelay, boolean lookup) {
        if (!(outcome instanceof GradingInferencePort.Unknown unknown) || !(unknown.peerAccepted() || lookup)) {
            return slowDelay;
        }
        GradingInferenceState state = recorded.state();
        boolean pending = state == GradingInferenceState.UNKNOWN
                || (lookup && state == GradingInferenceState.DISPATCHING);
        return pending ? pollDelay(recorded.attemptStartedAt(), slowDelay) : slowDelay;
    }

    /**
     * Short poll wait for a reservation of the given age, or the slow delay past the window. A missing
     * reservation instant gives no window at all (its age could never grow and the poll would not end), and
     * one in the future (clock skew between replicas) counts as age zero, which ends once the clock catches up.
     * @param createdAt start instant of the current attempt of the ledger row
     * @param slowDelay delay used outside the window
     * @return the wait before the next scheduled action
     */
    private java.time.Duration pollDelay(java.time.Instant createdAt, java.time.Duration slowDelay) {
        if (createdAt == null) {
            return slowDelay;
        }
        java.time.Instant now = clock.instant();
        java.time.Duration age = createdAt.isAfter(now) ? java.time.Duration.ZERO
                : java.time.Duration.between(createdAt, now);
        if (age.compareTo(properties.pollWindow()) >= 0) {
            return slowDelay;
        }
        java.time.Duration grown = age.dividedBy(POLL_GROWTH_DIVISOR);
        java.time.Duration wait = grown.compareTo(properties.pollDelay()) > 0 ? grown : properties.pollDelay();
        return wait.compareTo(properties.pollMaxDelay()) > 0 ? properties.pollMaxDelay() : wait;
    }

    private void finish(LlmGradingRecoveryService.Claim claim, LlmGradingInferenceStore.Snapshot snapshot,
            java.time.Duration delay) {
        if (snapshot.state() == GradingInferenceState.COMPLETED) {
            publish(claim);
        } else if (snapshot.state() == GradingInferenceState.REJECTED) {
            rejected(claim, snapshot);
        } else if (snapshot.state() == GradingInferenceState.CANCELLED) {
            fail(claim, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        } else {
            recovery.complete(claim, nextAction(snapshot.state()), clock.instant().plus(delay));
        }
    }

    private void release(LlmGradingRecoveryService.Claim claim) {
        recovery.complete(claim, GradingRecoveryAction.RETRY_DISPATCH, clock.instant().plus(properties.retryDelay()));
    }

    private static GradingRecoveryAction nextAction(GradingInferenceState state) {
        return switch (state) {
            case COMPLETED, REJECTED, CANCELLED -> GradingRecoveryAction.NONE;
            case NOT_DISPATCHED -> GradingRecoveryAction.RETRY_DISPATCH;
            default -> GradingRecoveryAction.RECONCILE;
        };
    }
}
