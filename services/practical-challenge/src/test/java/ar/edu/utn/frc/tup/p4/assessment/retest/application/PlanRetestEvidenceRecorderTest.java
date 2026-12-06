package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.PlanFacts;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerMetrics;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.Accepted;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.NotApplicable;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.Reason;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.Unavailable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What a retest run measures on the deterministic criteria of a plan: only those criteria, with the evaluator
 * of the original grading, stored as states and scores.
 */
class PlanRetestEvidenceRecorderTest {

    private static final UUID REGRADE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final RetestRepository retests = mock(RetestRepository.class);
    private final GradingPlanDeterministicEvaluator evaluator = mock(GradingPlanDeterministicEvaluator.class);
    private final PlanRetestEvidenceRecorder recorder = new PlanRetestEvidenceRecorder(retests, evaluator,
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();
    private final List<SourceFile> files = List.of(SourceFile.builder().path("A.java").content("class A {}").build());
    private final RunnerResult runner = mock(RunnerResult.class);

    @BeforeEach
    void thePlanIsPublished() {
        when(retests.findPlanFacts("attempt-1")).thenReturn(Optional.of(new PlanFacts(PlanRetestFixtures.json(),
                UUID.randomUUID())));
    }

    @Test
    void theAggregateFactsOfTheSandboxRunAreStoredForTheReinferenceAndNothingIsInventedForACopyThatDoesNotCompile() {
        when(evaluator.evaluate(any(), any(), eq(files), eq(runner)))
                .thenReturn(new Accepted(new BigDecimal("100")));
        when(runner.getCases()).thenReturn(List.of(mock(CaseResult.class), mock(CaseResult.class),
                mock(CaseResult.class)));
        when(runner.passedCount()).thenReturn(2L);
        RunnerMetrics metrics = mock(RunnerMetrics.class);
        when(metrics.getTimedOutCount()).thenReturn(1);
        when(runner.getMetrics()).thenReturn(metrics);

        recorder.record(REGRADE, attempt, files, runner);

        ArgumentCaptor<RetestRepository.SandboxFacts> facts = ArgumentCaptor.forClass(RetestRepository.SandboxFacts.class);
        verify(retests).insertPlanEvidence(eq(REGRADE), any(), facts.capture(), eq(NOW));
        assertThat(facts.getValue()).isEqualTo(new RetestRepository.SandboxFacts(3, 2, 1));

        RunnerResult broken = mock(RunnerResult.class);
        when(broken.getCases()).thenReturn(List.of());
        when(broken.getCompilationError()).thenReturn("does not compile");
        UUID other = UUID.randomUUID();
        recorder.record(other, attempt, files, broken);
        verify(retests).insertPlanEvidence(eq(other), any(), org.mockito.ArgumentMatchers.isNull(), eq(NOW));
    }

    @Test
    void everyDeterministicCriterionIsMeasuredAndTheAICriterionIsNeverTouched() {
        when(evaluator.evaluate(any(), eq("correctness"), eq(files), eq(runner)))
                .thenReturn(new Accepted(new BigDecimal("100")));
        when(evaluator.evaluate(any(), eq("naming"), eq(files), eq(runner)))
                .thenReturn(new NotApplicable(NotApplicable.Cause.NOTHING_TO_MEASURE));

        recorder.record(REGRADE, attempt, files, runner);

        ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
        verify(retests).insertPlanEvidence(eq(REGRADE), stored.capture(), any(), eq(NOW));
        assertThat(stored.getValue()).contains("\"correctness\"", "\"EVALUATED\"", "\"naming\"", "\"NOT_APPLICABLE\"")
                .doesNotContain("design").doesNotContain("class A");
        verify(evaluator, never()).evaluate(any(), eq("design"), any(), any());
    }

    @Test
    void aCriterionThatCouldNotBeMeasuredIsStoredAsUnresolvedNeverAsAZero() {
        when(evaluator.evaluate(any(), eq("correctness"), eq(files), eq(runner)))
                .thenReturn(new Unavailable(Reason.NO_COMPILE));
        when(evaluator.evaluate(any(), eq("naming"), eq(files), eq(runner)))
                .thenReturn(new Unavailable(Reason.TECHNICAL_FAILURE));

        recorder.record(REGRADE, attempt, files, runner);

        ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
        verify(retests).insertPlanEvidence(eq(REGRADE), stored.capture(), any(), eq(NOW));
        assertThat(stored.getValue()).contains("UNRESOLVED").doesNotContain("EVALUATED");
    }

    @Test
    void anAttemptWithoutAPublishedPlanRecordsNothing() {
        when(retests.findPlanFacts("attempt-1")).thenReturn(Optional.empty());

        recorder.record(REGRADE, attempt, files, runner);

        verify(retests, never()).insertPlanEvidence(any(), any(), any(), any());
    }

    @Test
    void aFailureOfTheRecorderNeverEscapesToTheRunner() {
        when(evaluator.evaluate(any(), any(), any(), any())).thenThrow(new IllegalStateException("boom"));

        recorder.record(REGRADE, attempt, files, runner);

        verify(retests, never()).insertPlanEvidence(any(), any(), any(), any());
    }
}
