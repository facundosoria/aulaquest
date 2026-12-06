package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.Accepted;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.NotApplicable;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Measures the deterministic criteria of a global grading plan on the run of a retest and stores the result.
 *
 * <p>It uses the same evaluator as the original grading, over the same plan document the attempt is pinned to,
 * so a criterion is measured in the same way the first time and again. It stores states and scores only. An
 * attempt that is not graded by a plan, or whose plan has not published a grade, records nothing.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class PlanRetestEvidenceRecorder implements RegradeEvidenceRecorder {

    /** State of a criterion that was measured. */
    static final String EVALUATED = "EVALUATED";

    /** State of a criterion with nothing to measure in the submission. */
    static final String NOT_APPLICABLE = "NOT_APPLICABLE";

    /** State of a criterion that could not be measured. */
    static final String UNRESOLVED = "UNRESOLVED";

    /** Codec of the plan document and of the stored measurements. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Persistence of the measurements and the plan of the attempt. */
    private final RetestRepository retests;

    /** The evaluator the original grading uses. */
    private final GradingPlanDeterministicEvaluator evaluator;

    /** Time source for the instant of the record. */
    private final Clock clock;

    /**
     * Creates the recorder.
     * @param retestRepository persistence of the measurements and the plan of the attempt
     * @param deterministicEvaluator the evaluator the original grading uses
     * @param timeSource time source
     */
    public PlanRetestEvidenceRecorder(RetestRepository retestRepository,
            GradingPlanDeterministicEvaluator deterministicEvaluator, Clock timeSource) {
        this.retests = retestRepository;
        this.evaluator = deterministicEvaluator;
        this.clock = timeSource;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void record(UUID regradeId, AttemptEntity attempt, List<SourceFile> files, RunnerResult runnerResult) {
        try {
            var facts = retests.findPlanFacts(attempt.getId());
            if (facts.isEmpty()) {
                return;
            }
            GradingPlanDocument document = JSON.readValue(facts.get().documentContent(), GradingPlanDocument.class);
            Map<String, Entry> measured = new LinkedHashMap<>();
            for (GradingPlanDocument.Item item : document.items()) {
                if (item.source() == GradingPlan.Source.DETERMINISTIC) {
                    measured.put(item.itemId(), entryOf(evaluator.evaluate(document, item.itemId(), files,
                            runnerResult)));
                }
            }
            retests.insertPlanEvidence(regradeId, JSON.writeValueAsString(measured), factsOf(runnerResult),
                    clock.instant());
        } catch (RuntimeException failure) {
            log.warn("The plan evidence of re-correction {} could not be recorded: {}", regradeId,
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void recordTypeGate(UUID regradeId, boolean met) {
        try {
            retests.recordPlanEvidenceTypeGate(regradeId, met);
        } catch (RuntimeException failure) {
            log.warn("The type gate of re-correction {} could not be recorded: {}", regradeId,
                    failure.getClass().getSimpleName());
        }
    }

    private static RetestRepository.SandboxFacts factsOf(RunnerResult result) {
        if (result == null || result.getCases() == null || result.getCompilationError() != null) {
            return null;
        }
        int total = result.getCases().size();
        int passed = (int) result.passedCount();
        int timedOut = result.getMetrics() == null ? 0 : result.getMetrics().getTimedOutCount();
        return passed > total || timedOut > total - passed ? null
                : new RetestRepository.SandboxFacts(total, passed, timedOut);
    }

    private static Entry entryOf(GradingPlanDeterministicEvaluator.Outcome outcome) {
        if (outcome instanceof Accepted accepted) {
            return new Entry(EVALUATED, accepted.score());
        }
        return new Entry(outcome instanceof NotApplicable ? NOT_APPLICABLE : UNRESOLVED, null);
    }

    /**
     * The measurement of one criterion, as stored.
     *
     * @param state EVALUATED, NOT_APPLICABLE or UNRESOLVED
     * @param score the accepted score, only for EVALUATED
     */
    record Entry(String state, BigDecimal score) {
    }
}
