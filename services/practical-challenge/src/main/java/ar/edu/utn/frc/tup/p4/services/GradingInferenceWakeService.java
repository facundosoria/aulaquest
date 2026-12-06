package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingReviewContract;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Brings forward the lookup of an inference the LLM service announced as done.
 *
 * <p>It never records an outcome nor dispatches: it only moves the next
 * recovery action of a pending row to now, so the recovery job reads the
 * outcome (GET) on its next tick. An event that matches nothing or arrives
 * twice changes nothing.
 */
@Service
@RequiredArgsConstructor
public class GradingInferenceWakeService {
    /** Shared ledger rows. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Shared time source. */
    private final Clock clock;

    /**
     * Wakes the ledger row an announced wire identity belongs to.
     * @param wireInferenceId identity the finished call travelled under
     * @param attemptId attempt reference sent with the request, or {@code null}
     * @return number of rows whose lookup was brought forward
     */
    @Transactional
    public int wake(UUID wireInferenceId, String attemptId) {
        int woken = 0;
        for (LlmGradingInferenceEntity row : candidates(wireInferenceId, attemptId)) {
            if (travelsAs(row, wireInferenceId)) {
                woken += inferences.wakeRecovery(row.getId(), clock.instant());
            }
        }
        return woken;
    }

    // A first call travels under the ledger identity; a retry or the review
    // derive from it, so they are found by the attempt reference echoed back.
    private List<LlmGradingInferenceEntity> candidates(UUID wireInferenceId, String attemptId) {
        if (attemptId == null || attemptId.isBlank()) {
            return inferences.findById(wireInferenceId).map(List::of).orElse(List.of());
        }
        return inferences.findAllByAttemptIdOrderById(attemptId);
    }

    private static boolean travelsAs(LlmGradingInferenceEntity row, UUID wireInferenceId) {
        return wireInferenceId.equals(GradingWireRequest.wireInferenceId(row.getId(), row.getAttemptNo()))
                || wireInferenceId.equals(reviewId(row.getId()));
    }

    // Same derivation LlmSemanticFeedbackReviewer uses for its second inference.
    private static UUID reviewId(UUID inferenceId) {
        return UUID.nameUUIDFromBytes((inferenceId + ":" + GradingReviewContract.TEMPLATE)
                .getBytes(StandardCharsets.UTF_8));
    }
}
