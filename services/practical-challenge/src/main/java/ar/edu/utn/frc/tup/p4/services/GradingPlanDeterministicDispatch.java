package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSourceReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Advances the deterministic items of a due plan run.
 *
 * <p>Each item is measured from the frozen delivery: catalog criteria read the retained sources and
 * the correctness dimension reads the raw runner outcome retained with the execution. When that
 * outcome cannot be reproduced, the item goes to review instead of inventing a score. Language model
 * items are never claimed here: their reservation needs the live permission, switch and spending
 * gates, which stay in their own boundary.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class GradingPlanDeterministicDispatch {

    /** Reads the original policy and its criteria. */
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Sources this dispatcher can evaluate. */
    private static final Set<GradingPlan.Source> DETERMINISTIC = Set.of(GradingPlan.Source.DETERMINISTIC);

    /** Durable claims, acceptance and review. */
    private final GradingPlanRunService runs;
    /** Original run identity, for its frozen attempt. */
    private final GradingPlanRunJpaRepository runRows;
    /** Original immutable plan documents. */
    private final GradingPlanVersionJpaRepository versions;
    /** Frozen executions carrying the retained runner outcome. */
    private final ExecutionJpaRepository executions;
    /** Frozen delivery sources; absent outside an equipped deployment. */
    private final ObjectProvider<GradingSourceReader> sources;
    /** Per-criterion deterministic adapters. */
    private final GradingPlanDeterministicEvaluator evaluator;

    /**
     * Advances one bounded batch of due runs, isolating each run.
     * @param now dispatch instant
     * @param batch maximum runs per pass
     * @return number of items accepted
     */
    public int dispatch(Instant now, int batch) {
        int accepted = 0;
        for (UUID runId : runs.due(now, batch)) {
            try {
                accepted += advance(runId, now);
            } catch (RuntimeException failure) {
                log.warn("GRADING_PLAN_DISPATCH_FAILED runId={} ({})", runId, failure.getClass().getSimpleName());
            }
        }
        return accepted;
    }

    private int advance(UUID runId, Instant now) {
        int accepted = 0;
        Optional<GradingPlanRunService.Claim> claim = runs.claimNext(runId, now, DETERMINISTIC);
        while (claim.isPresent()) {
            if (!measure(claim.orElseThrow(), now)) {
                return accepted;
            }
            accepted++;
            claim = runs.claimNext(runId, now, DETERMINISTIC);
        }
        return accepted;
    }

    private boolean measure(GradingPlanRunService.Claim claim, Instant now) {
        GradingPlanDocument document = versions.findById(claim.planVersionId())
                .map(version -> JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class))
                .orElse(null);
        Optional<String> attemptId = runRows.findAttemptIdentity(claim.runId());
        if (document == null || attemptId.isEmpty()) {
            runs.requireReview(claim, GradingPlanRunService.ReviewReason.PLAN_UNAVAILABLE, now);
            return false;
        }
        Optional<List<SourceFile>> files = frozenSources(attemptId.orElseThrow(), claim.submittedSha());
        if (files.isEmpty()) {
            runs.requireReview(claim, GradingPlanRunService.ReviewReason.SOURCES_UNAVAILABLE, now);
            return false;
        }
        Optional<RunnerResult> runner = retainedRunner(claim);
        if (runner.isEmpty()) {
            runs.requireReview(claim, GradingPlanRunService.ReviewReason.EVIDENCE_UNAVAILABLE, now);
            return false;
        }
        var outcome = evaluator.evaluate(document, claim.itemId(), files.orElseThrow(), runner.orElseThrow());
        return switch (outcome) {
            case GradingPlanDeterministicEvaluator.Accepted accepted -> {
                if (accepted.evidence() == null) {
                    runs.completeDeterministic(claim, accepted.score(), now);
                } else {
                    runs.completeDeterministic(claim, accepted.score(), accepted.evidence(), now);
                }
                yield true;
            }
            case GradingPlanDeterministicEvaluator.NotApplicable notApplicable ->
                    runs.markNotApplicable(claim, notApplicable.cause(), now);
            case GradingPlanDeterministicEvaluator.Unavailable unavailable -> {
                runs.requireReview(claim, reviewReason(unavailable.reason()), now);
                yield false;
            }
        };
    }

    private static GradingPlanRunService.ReviewReason reviewReason(GradingPlanDeterministicEvaluator.Reason reason) {
        return switch (reason) {
            case EVIDENCE_UNAVAILABLE -> GradingPlanRunService.ReviewReason.EVIDENCE_UNAVAILABLE;
            case NO_COMPILE -> GradingPlanRunService.ReviewReason.NO_COMPILE;
            case ADAPTER_UNAVAILABLE -> GradingPlanRunService.ReviewReason.ADAPTER_UNAVAILABLE;
            case LANGUAGE_NOT_APPLICABLE -> GradingPlanRunService.ReviewReason.LANGUAGE_NOT_APPLICABLE;
            case TEACHER_CONFIRMATION_REQUIRED -> GradingPlanRunService.ReviewReason.TEACHER_CONFIRMATION_REQUIRED;
            case TECHNICAL_FAILURE -> GradingPlanRunService.ReviewReason.TECHNICAL_FAILURE;
        };
    }

    private Optional<List<SourceFile>> frozenSources(String attemptId, String submittedSha) {
        GradingSourceReader reader = sources.getIfAvailable();
        if (reader == null) {
            return Optional.empty();
        }
        try {
            List<SourceFile> files = reader.read(attemptId, submittedSha);
            return files == null || files.isEmpty() ? Optional.empty() : Optional.of(files);
        } catch (RuntimeException unavailable) {
            log.warn("Frozen sources unavailable for attempt {} ({})", attemptId,
                    unavailable.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private Optional<RunnerResult> retainedRunner(GradingPlanRunService.Claim claim) {
        return executions.findById(claim.executionId())
                .filter(execution -> execution.getType() == ExecutionType.SUBMIT
                        && execution.getStatus() == ExecutionStatus.DONE)
                .flatMap(execution -> StoredRunnerResult.read(execution.getRunnerResult())
                        .flatMap(StoredRunnerResult::toRunnerResult));
    }
}
