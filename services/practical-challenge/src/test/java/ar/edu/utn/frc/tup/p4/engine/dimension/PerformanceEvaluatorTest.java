package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PerformanceEvaluatorTest {

    private final PerformanceEvaluator evaluator = new PerformanceEvaluator();

    @Test
    void theScoreDependsOnTimeOnlyNotOnMemory() {
        DimensionScore lean = evaluate(caseOf(100, 1));
        DimensionScore hungry = evaluate(caseOf(100, 900_000));

        assertEquals(0, BigDecimal.valueOf(100).compareTo(lean.getSubScore()));
        assertEquals(0, lean.getSubScore().compareTo(hungry.getSubScore()));
    }

    @Test
    void theTimeBucketsGiveTheirScore() {
        assertEquals(0, BigDecimal.valueOf(100).compareTo(evaluate(caseOf(300, 0)).getSubScore()));
        assertEquals(0, BigDecimal.valueOf(75).compareTo(evaluate(caseOf(900, 0)).getSubScore()));
        assertEquals(0, BigDecimal.valueOf(40).compareTo(evaluate(caseOf(2100, 0)).getSubScore()));
        assertEquals(0, BigDecimal.ZERO.compareTo(evaluate(caseOf(2101, 0)).getSubScore()));
    }

    @Test
    void aTimedOutCaseScoresZero() {
        CaseResult aborted = CaseResult.builder().caseId("a").passed(false).timedOut(true).build();

        assertEquals(0, BigDecimal.ZERO.compareTo(evaluate(aborted).getSubScore()));
    }

    @Test
    void anUnknownTimeIsNeverScoredAsAPerfectZero() {
        CaseResult noTime = CaseResult.builder().caseId("A#a").passed(true).timeUnknown(true).build();

        DimensionScore score = evaluate(noTime);

        assertEquals(DimensionState.NOT_APPLICABLE, score.getState());
        assertNull(score.getSubScore());
    }

    @Test
    void oneCaseWithoutTimeMakesTheWholeDimensionNotApplicable() {
        CaseResult known = caseOf(100, 0);
        CaseResult unknown = CaseResult.builder().caseId("A#b").passed(true).timeUnknown(true).build();

        DimensionScore score = evaluator.evaluate(EvaluationContext.builder()
                .runnerResult(RunnerResult.of(null, List.of(known, unknown))).build());

        assertEquals(DimensionState.NOT_APPLICABLE, score.getState());
    }

    @Test
    void aTimedOutCaseWithoutTimeStillScoresZeroBecauseItsCauseIsKnown() {
        CaseResult aborted = CaseResult.builder().caseId("a").passed(false).timedOut(true).timeUnknown(true).build();

        DimensionScore score = evaluate(aborted);

        assertEquals(DimensionState.COMPLETED, score.getState());
        assertEquals(0, BigDecimal.ZERO.compareTo(score.getSubScore()));
    }

    private CaseResult caseOf(long timeMs, long ramKb) {
        return CaseResult.builder().caseId("A#a").passed(true).executionTimeMs(timeMs).ramKb(ramKb).build();
    }

    private DimensionScore evaluate(CaseResult caseResult) {
        return evaluator.evaluate(EvaluationContext.builder()
                .runnerResult(RunnerResult.of(null, List.of(caseResult))).build());
    }
}
