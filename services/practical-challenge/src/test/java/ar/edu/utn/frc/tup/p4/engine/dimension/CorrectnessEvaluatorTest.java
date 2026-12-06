package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Scoring of the correctness dimension from a runner result. */
class CorrectnessEvaluatorTest {

    private final CorrectnessEvaluator evaluator = new CorrectnessEvaluator();

    @Test
    void staysPendingWhileTheSandboxHasNotAnswered() {
        DimensionScore score = evaluator.evaluate(EvaluationContext.builder().runnerResult(null).build());

        assertEquals(DimensionType.CORRECTNESS, score.getDimensionType());
        assertEquals(EvaluationSource.SANDBOX, score.getSource());
        assertEquals(DimensionState.PENDING_SANDBOX, score.getState());
        assertNull(score.getSubScore());
    }

    @Test
    void usesTheSuppliedWeightedScoreWhenPresent() {
        BigDecimal weighted = new BigDecimal("73.50");
        RunnerResult result = RunnerResult.fromSandbox(null, List.of(passed(), failed()), weighted);

        DimensionScore score = evaluator.evaluate(EvaluationContext.builder().runnerResult(result).build());

        assertEquals(DimensionState.COMPLETED, score.getState());
        assertEquals(0, score.getSubScore().compareTo(weighted));
    }

    @Test
    void scoresZeroWhenNoCaseRan() {
        RunnerResult result = RunnerResult.of(null, List.of());

        DimensionScore score = evaluator.evaluate(EvaluationContext.builder().runnerResult(result).build());

        assertEquals(0, score.getSubScore().compareTo(BigDecimal.ZERO));
    }

    @Test
    void scoresThePassingShareRoundedHalfUp() {
        RunnerResult result = RunnerResult.of(null, List.of(passed(), passed(), failed()));

        DimensionScore score = evaluator.evaluate(EvaluationContext.builder().runnerResult(result).build());

        assertEquals(0, score.getSubScore().compareTo(new BigDecimal("66.67")));
    }

    private CaseResult passed() {
        return CaseResult.builder().caseId("case").passed(true).build();
    }

    private CaseResult failed() {
        return CaseResult.builder().caseId("case").passed(false).build();
    }
}
