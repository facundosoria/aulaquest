package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Sends a plan inference whose outcome never became known again, under a new wire identity.
 *
 * <p>The previous attempt is cancelled at the peer on a best-effort basis (a failed cancel never blocks the
 * resend, and with the peer's budget release it also frees the reservation), then it is abandoned locally and the
 * ordinary retry service decides, inside its budget, whether another attempt is prepared.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingInferenceResendService {

    /** Durable inference rows. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Local abandonment under the row lock. */
    private final LlmGradingInferenceStore store;
    /** Peer transport; absent until the endpoint exists. */
    private final ObjectProvider<LlmInferenceTransport> transport;
    /** Actual cohort of the attempt; the attempt identity is never a course identifier. */
    private final AttemptJpaRepository attempts;
    /** Attempt budget and wire identity of the next call. */
    private final GradingInferenceRetryService retries;

    /**
     * Cancels the uncertain attempt of a plan operation and prepares it to be sent again.
     * @param operationId original item operation, equal to the inference identity
     * @param now resend instant
     * @return true when another attempt was prepared; false when the operation is not uncertain any more or its
     *         retry budget is spent, in which case the caller decides what the item does next
     */
    public boolean resend(UUID operationId, Instant now) {
        var row = inferences.findById(operationId).orElse(null);
        if (row == null || row.getPlanOperationId() == null
                || row.getState() != GradingInferenceState.UNKNOWN
                && row.getState() != GradingInferenceState.DISPATCHING) {
            return false;
        }
        if (!abandon(operationId, now)) {
            return false;
        }
        boolean scheduled = retries.scheduleRetry(operationId);
        log.info("GRADING_INFERENCE_RESEND inferenceId={} previousAttempt={} scheduled={}", operationId,
                row.getAttemptNo(), scheduled);
        return scheduled;
    }

    /**
     * Cancels the uncertain attempt at the peer, best effort, and abandons it locally without scheduling another
     * one, so the caller decides what is sent next.
     * @param operationId original item operation, equal to the inference identity
     * @param now abandonment instant
     * @return true when the attempt was abandoned; false when it is not uncertain any more
     */
    public boolean abandon(UUID operationId, Instant now) {
        var row = inferences.findById(operationId).orElse(null);
        if (row == null || row.getPlanOperationId() == null
                || row.getState() != GradingInferenceState.UNKNOWN
                && row.getState() != GradingInferenceState.DISPATCHING) {
            return false;
        }
        cancelAtThePeer(operationId, row.getAttemptId(), row.getAttemptNo());
        try {
            store.abandonUncertain(operationId, now);
            return true;
        } catch (IllegalStateException movedMeanwhile) {
            // Another worker recorded an outcome after the row was read: its result decides, not this abandonment.
            log.info("GRADING_INFERENCE_RESEND_SKIPPED inferenceId={} reason=NOT_UNCERTAIN", operationId);
            return false;
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void cancelAtThePeer(UUID operationId, String attemptId, int attemptNo) {
        var peer = transport.getIfAvailable();
        String cohort = attempts.findById(attemptId).map(AttemptEntity::getCourseCohortId).orElse(null);
        if (peer == null || cohort == null || cohort.isBlank()) {
            return;
        }
        try {
            peer.cancel(cohort, GradingWireRequest.wireInferenceId(operationId, attemptNo));
        } catch (RuntimeException unreachable) {
            // The resend never depends on the peer answering the cancel.
            log.debug("Cancellation of {} attempt {} was not accepted by the peer", operationId, attemptNo,
                    unreachable);
        }
    }
}
