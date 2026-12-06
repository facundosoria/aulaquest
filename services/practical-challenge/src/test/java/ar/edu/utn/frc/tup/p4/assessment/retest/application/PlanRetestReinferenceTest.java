package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.AiReinference;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestChange;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.PlanFacts;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.PlanRunItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.RecordedFacts;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.SandboxFacts;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingExecutionEvidenceReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest.ExecutionEvidence;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.services.GradingPlanRunService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanRunService.RetestProgress;
import ar.edu.utn.frc.tup.p4.services.GradingPlanRunService.RetestSeed;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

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
 * When the AI criteria of an attempt graded by a plan are scored again: only if the sandbox facts changed, only for
 * a batch that asked for it, and only after a professor authorized the spend.
 */
@SuppressWarnings("unchecked")
class PlanRetestReinferenceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID REGRADE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ORIGINAL_RUN = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID RETEST_RUN = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final RetestRepository retests = mock(RetestRepository.class);
    private final GradingPlanRunService runs = mock(GradingPlanRunService.class);
    private final GradingExecutionEvidenceReader original = mock(GradingExecutionEvidenceReader.class);
    private final ObjectProvider<GradingExecutionEvidenceReader> originalProvider = mock(ObjectProvider.class);
    private final PlanRetestGrader grader = new PlanRetestGrader(retests, runs, originalProvider,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void thePlanWasPublishedAndTheOriginalEvidenceWas5Of5() {
        when(originalProvider.getIfAvailable()).thenReturn(original);
        when(original.read(ATTEMPT)).thenReturn(new ExecutionEvidence("sandbox-1", 5, 5, 5, 0));
        when(retests.findPlanFacts(ATTEMPT)).thenReturn(Optional.of(new PlanFacts(PlanRetestFixtures.json(),
                ORIGINAL_RUN)));
        when(retests.findPlanRunItems(ORIGINAL_RUN)).thenReturn(List.of(
                new PlanRunItem("correctness", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("naming", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("design", "EVALUATED", new BigDecimal("80"))));
        when(retests.findPlanEvidence(REGRADE)).thenReturn(Optional.of(
                "{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                        + "\"naming\":{\"state\":\"EVALUATED\",\"score\":50}}"));
    }

    @Test
    void theKeepPolicyNeverAsksTheAIEvaluatorAndKeepsItsScore() {
        RetestItemView view = assess(RetestLlmPolicy.KEEP, planItem(null), new SandboxFacts(5, 3, 0));

        assertThat(view.ai()).isNull();
        assertThat(view.planQuality()).isEqualByComparingTo("84.00");
    }

    @Test
    void factsThatDidNotChangeNeedNoReinferenceAndKeepTheScore() {
        RetestItemView view = assess(RetestLlmPolicy.REINFER_CHANGED, planItem(null), new SandboxFacts(5, 5, 0));

        assertThat(view.ai()).isNull();
        assertThat(view.planQuality()).isEqualByComparingTo("84.00");
    }

    @Test
    void factsThatChangedWaitForTheAuthorizationAndShowHowManyCallsItTakes() {
        RetestItemView view = assess(RetestLlmPolicy.REINFER_CHANGED, planItem(null), new SandboxFacts(5, 3, 0));

        assertThat(view.ai()).isEqualTo(new AiReinference(AiReinference.State.AWAITING_AUTHORIZATION, 1));
        assertThat(view.planQuality()).as("no grade is proposed from scores the AI would replace").isNull();
    }

    @Test
    void anItemThatWaitsForTheAuthorizationNeverProposesTheGradeTheAiWouldReplace() {
        RetestItem item = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), ATTEMPT,
                RetestGradingKind.PLAN, RetestItemStatus.DISPATCHED, null, new BigDecimal("70.27"), 1, REGRADE,
                null, null, null, false);
        RetestItemView published = new RetestItemView(item, RegradeStatus.COMPLETED, null, null,
                new BigDecimal("70.27"), null, null, null);

        RetestItemView view = assess(RetestLlmPolicy.REINFER_CHANGED, published, new SandboxFacts(5, 3, 0));

        assertThat(view.ai().state()).isEqualTo(AiReinference.State.AWAITING_AUTHORIZATION);
        assertThat(view.proposedQuality()).isNull();
        assertThat(view.change()).isEqualTo(RetestChange.UNKNOWN);
    }

    @Test
    void originalFactsThatCannotBeReadCountAsChangedBecauseNothingCanBeCompared() {
        when(original.read(ATTEMPT)).thenThrow(new IllegalStateException("no evidence"));

        RetestItemView view = assess(RetestLlmPolicy.REINFER_CHANGED, planItem(null), new SandboxFacts(5, 5, 0));

        assertThat(view.ai().state()).isEqualTo(AiReinference.State.AWAITING_AUTHORIZATION);
    }

    @Test
    void withoutTheFactsOfTheRetestTheScoresAreKept() {
        when(retests.findSandboxFacts(REGRADE)).thenReturn(Optional.empty());

        RetestItemView view = grader.assess(RetestLlmPolicy.REINFER_CHANGED, planItem(null));

        assertThat(view.ai()).isNull();
        assertThat(view.planQuality()).isEqualByComparingTo("84.00");
    }

    @Test
    void aRunThatFinishedProposesTheGradeItsCriteriaCompute() {
        when(runs.retestProgress(RETEST_RUN)).thenReturn(new RetestProgress(
                GradingPlanRunEntity.State.READY_TO_PUBLISH, Optional.of(new BigDecimal("95.00"))));

        RetestItemView view = grader.assess(RetestLlmPolicy.REINFER_CHANGED, planItem(RETEST_RUN));

        assertThat(view.planQuality()).isEqualByComparingTo("95.00");
        assertThat(view.ai()).isEqualTo(new AiReinference(AiReinference.State.READY, 1));
    }

    @Test
    void aFinishedRunWhoseMandatoryGateFailedProposesZeroWhateverItsCriteriaCompute() {
        when(runs.retestProgress(RETEST_RUN)).thenReturn(new RetestProgress(
                GradingPlanRunEntity.State.READY_TO_PUBLISH, Optional.of(new BigDecimal("95.00"))));
        when(retests.findPlanEvidenceTypeGate(REGRADE)).thenReturn(Optional.of(false));

        RetestItemView view = grader.assess(RetestLlmPolicy.REINFER_CHANGED, planItem(RETEST_RUN));

        assertThat(view.planQuality()).isEqualByComparingTo("0.00");
    }

    @Test
    void aFinishedRunWhoseMandatoryGateHeldKeepsItsProposal() {
        when(runs.retestProgress(RETEST_RUN)).thenReturn(new RetestProgress(
                GradingPlanRunEntity.State.READY_TO_PUBLISH, Optional.of(new BigDecimal("95.00"))));
        when(retests.findPlanEvidenceTypeGate(REGRADE)).thenReturn(Optional.of(true));

        assertThat(grader.assess(RetestLlmPolicy.REINFER_CHANGED, planItem(RETEST_RUN)).planQuality())
                .isEqualByComparingTo("95.00");
    }

    @Test
    void aRunThatIsStillWorkingIsRunningAndOneThatNeedsAProfessorIsUnavailable() {
        when(runs.retestProgress(RETEST_RUN)).thenReturn(new RetestProgress(GradingPlanRunEntity.State.RUNNING,
                Optional.empty()));
        assertThat(grader.assess(RetestLlmPolicy.REINFER_CHANGED, planItem(RETEST_RUN)).ai().state())
                .isEqualTo(AiReinference.State.RUNNING);

        when(runs.retestProgress(RETEST_RUN)).thenReturn(new RetestProgress(
                GradingPlanRunEntity.State.REVIEW_REQUIRED, Optional.empty()));
        RetestItemView unavailable = grader.assess(RetestLlmPolicy.REINFER_CHANGED, planItem(RETEST_RUN));

        assertThat(unavailable.ai().state()).isEqualTo(AiReinference.State.UNAVAILABLE);
        assertThat(unavailable.planQuality()).isNull();
    }

    @Test
    void otherKindsOfAttemptAndRunsThatDidNotFinishAreLeftAsTheyAre() {
        RetestItem engine = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), ATTEMPT,
                RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED, null, BigDecimal.TEN, 1, REGRADE, null, null, null, false);
        RetestItemView untouched = new RetestItemView(engine, RegradeStatus.COMPLETED, BigDecimal.ONE, null, null, null,
                null, null);
        RetestItemView pending = new RetestItemView(planItem(null).item(), RegradeStatus.PENDING, null, null, null,
                null, null, null);

        assertThat(grader.assess(RetestLlmPolicy.REINFER_CHANGED, untouched)).isSameAs(untouched);
        assertThat(grader.assess(RetestLlmPolicy.REINFER_CHANGED, pending)).isSameAs(pending);
    }

    @Test
    void authorizingStartsARunWithTheNewMeasurementsAndOnlyTheAICriterionPending() {
        when(runs.startRetest(eq(ORIGINAL_RUN), eq(REGRADE), any(), any())).thenReturn(RETEST_RUN);
        RetestItemView view = planItem(null);

        assertThat(grader.authorize(view, "professor-1")).isTrue();

        ArgumentCaptor<List<RetestSeed>> seeds = ArgumentCaptor.forClass(List.class);
        verify(runs).startRetest(eq(ORIGINAL_RUN), eq(REGRADE), seeds.capture(), eq(NOW));
        assertThat(seeds.getValue()).extracting(RetestSeed::itemId, RetestSeed::state).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple("correctness", GradingPlanItemResult.State.EVALUATED),
                org.assertj.core.groups.Tuple.tuple("naming", GradingPlanItemResult.State.EVALUATED),
                org.assertj.core.groups.Tuple.tuple("design", GradingPlanItemResult.State.WAITING_TIER));
        assertThat(seeds.getValue().stream().filter(seed -> "correctness".equals(seed.itemId())).findFirst()
                .orElseThrow().score()).isEqualByComparingTo("100");
        verify(retests).markAiAuthorized(view.item().itemId(), RETEST_RUN, "professor-1", NOW);
    }

    @Test
    void aCriterionThatCannotBeResolvedStopsTheAuthorizationInsteadOfInventingAScore() {
        when(retests.findPlanEvidence(REGRADE)).thenReturn(Optional.of(
                "{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},\"naming\":{\"state\":\"UNRESOLVED\"}}"));

        assertThat(grader.authorize(planItem(null), "professor-1")).isFalse();

        verify(runs, never()).startRetest(any(), any(), any(), any());
        verify(retests, never()).markAiAuthorized(any(), any(), any(), any());
    }

    @Test
    void aFailureWhileStartingTheRunIsAnsweredWithFalseAndNothingIsRecorded() {
        when(runs.startRetest(any(), any(), any(), any())).thenThrow(new IllegalStateException("boom"));

        assertThat(grader.authorize(planItem(null), "professor-1")).isFalse();

        verify(retests, never()).markAiAuthorized(any(), any(), any(), any());
    }

    private RetestItemView assess(RetestLlmPolicy policy, RetestItemView view, SandboxFacts facts) {
        when(retests.findSandboxFacts(REGRADE)).thenReturn(Optional.of(new RecordedFacts("sandbox-2", facts)));
        return grader.assess(policy, view);
    }

    private static RetestItemView planItem(UUID planRunId) {
        RetestItem item = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), ATTEMPT,
                RetestGradingKind.PLAN, RetestItemStatus.DISPATCHED, null, new BigDecimal("50.00"), 1, REGRADE, null,
                null, planRunId, planRunId != null);
        return new RetestItemView(item, RegradeStatus.COMPLETED, null, null, null, null, null, null);
    }
}
