package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInputTooLargeException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Advances the language model criteria of a due plan run.
 *
 * <p>It claims only the non deterministic items of the earliest unfinished tier and hands each one
 * to the live authority boundary, which resolves the current master permission and the switch frozen
 * with the attempt before the shared ledger allocates the operation. A refused reservation leaves
 * the item exactly as that boundary decided: waiting when the permission cannot be established, or
 * in review when the teacher owns the decision. The scope of the spend is the pinned plan itself:
 * one approved criterion is one operation, deduplicated in the inference ledger.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanComponentDispatch {

    /** Sources this dispatcher can send to the peer. */
    private static final Set<GradingPlan.Source> LANGUAGE_MODEL = Set.of(GradingPlan.Source.NON_DETERMINISTIC);

    /** Durable claims and tier barriers. */
    private final GradingPlanRunService runs;
    /** Live permission, frozen switch and the pinned-plan budget. */
    private final GradingPlanInferenceAdmission admission;
    /** Trusted input of one original criterion. */
    private final GradingPlanComponentRequestFactory requests;

    /**
     * Advances one bounded batch of due runs, isolating each run.
     * @param now dispatch instant
     * @param batch maximum runs per pass
     * @return number of operations reserved now
     */
    public int dispatch(Instant now, int batch) {
        int reserved = 0;
        for (UUID runId : runs.due(now, batch)) {
            try {
                reserved += advance(runId, now);
            } catch (RuntimeException failure) {
                log.warn("GRADING_PLAN_COMPONENT_DISPATCH_FAILED runId={} ({})", runId,
                        failure.getClass().getSimpleName());
            }
        }
        return reserved;
    }

    private int advance(UUID runId, Instant now) {
        int reserved = 0;
        Optional<GradingPlanRunService.Claim> claim = runs.claimNext(runId, now, LANGUAGE_MODEL);
        while (claim.isPresent()) {
            var current = claim.orElseThrow();
            Optional<GradingInferenceRequest> request;
            try {
                request = requests.prepare(current);
            } catch (GradingInputTooLargeException tooLarge) {
                runs.requireReview(current, GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE, now);
                return reserved;
            }
            if (request.isEmpty()) {
                runs.requireReview(current, GradingPlanRunService.ReviewReason.ADAPTER_UNAVAILABLE, now);
                return reserved;
            }
            if (admission.reserve(current, request.orElseThrow(), now).isEmpty()) {
                return reserved;
            }
            reserved++;
            claim = runs.claimNext(runId, now, LANGUAGE_MODEL);
        }
        return reserved;
    }
}
