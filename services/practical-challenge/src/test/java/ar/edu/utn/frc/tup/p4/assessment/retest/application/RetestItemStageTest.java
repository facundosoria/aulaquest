package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.AiReinference;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStage;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The stage each attempt of a batch shows is the classification the summary counts, so a row never says
 * something the counts above it do not.
 */
class RetestItemStageTest {

    private static final BigDecimal PREVIOUS = new BigDecimal("70.00");

    @Test
    void anAttemptNotHandedToARunnerIsWaiting() {
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.QUEUED, null, null)))
                .isEqualTo(RetestItemStage.WAITING);
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.CLAIMED, null, null)))
                .isEqualTo(RetestItemStage.WAITING);
    }

    @Test
    void aDispatchedRunWithoutAResultIsRunningAndOneWithAGradeIsReady() {
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED,
                RegradeStatus.PENDING, null))).isEqualTo(RetestItemStage.RUNNING);
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED,
                RegradeStatus.COMPLETED, new BigDecimal("63.00")))).isEqualTo(RetestItemStage.READY);
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED,
                RegradeStatus.NO_COMPILE, null))).isEqualTo(RetestItemStage.READY);
    }

    @Test
    void aRunThatEndedWithoutAGradeHasFailedBeforeTheConfirmationSaysSo() {
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED,
                RegradeStatus.ERROR, null))).isEqualTo(RetestItemStage.FAILED);
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.FAILED, null, null)))
                .isEqualTo(RetestItemStage.FAILED);
    }

    @Test
    void theReinferenceDecidesWhileTheAiIsWaitingRunningOrUnavailable() {
        RetestItemView plan = view(RetestGradingKind.PLAN, RetestItemStatus.DISPATCHED, RegradeStatus.COMPLETED, null);

        assertThat(RetestSummary.stageOf(plan.withAi(new AiReinference(AiReinference.State.AWAITING_AUTHORIZATION, 2))))
                .isEqualTo(RetestItemStage.AWAITING_AI);
        assertThat(RetestSummary.stageOf(plan.withAi(new AiReinference(AiReinference.State.RUNNING, 2))))
                .isEqualTo(RetestItemStage.RUNNING);
        assertThat(RetestSummary.stageOf(plan.withAi(new AiReinference(AiReinference.State.UNAVAILABLE, 2))))
                .isEqualTo(RetestItemStage.FAILED);
    }

    @Test
    void aFirstGradeRunsInTheOrdinaryPipelineUntilItsCorrectionFinishes() {
        assertThat(RetestSummary.stageOf(first(null, null))).isEqualTo(RetestItemStage.RUNNING);
        assertThat(RetestSummary.stageOf(first("PARTIAL", null))).isEqualTo(RetestItemStage.RUNNING);
        assertThat(RetestSummary.stageOf(first("COMPLETED", new BigDecimal("100.00"))))
                .isEqualTo(RetestItemStage.FIRST_GRADED);
        assertThat(RetestSummary.stageOf(first("ERROR", null))).isEqualTo(RetestItemStage.FAILED);
    }

    @Test
    void skippedAndSettledAttemptsKeepTheirStage() {
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.SKIPPED, null, null)))
                .isEqualTo(RetestItemStage.SKIPPED);
        assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, RetestItemStatus.GRADED, null, null)))
                .isEqualTo(RetestItemStage.FIRST_GRADED);
        for (RetestItemStatus settled : List.of(RetestItemStatus.APPLIED, RetestItemStatus.UNCHANGED,
                RetestItemStatus.EXCLUDED, RetestItemStatus.SUPERSEDED, RetestItemStatus.CONFLICT)) {
            assertThat(RetestSummary.stageOf(view(RetestGradingKind.ENGINE, settled, RegradeStatus.COMPLETED,
                    PREVIOUS))).isEqualTo(RetestItemStage.SETTLED);
        }
    }

    private static RetestItemView view(RetestGradingKind kind, RetestItemStatus status, RegradeStatus run,
            BigDecimal quality) {
        RetestReasonCode reason = status == RetestItemStatus.SKIPPED ? RetestReasonCode.NOT_GRADED : null;
        RetestItem item = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "attempt", kind,
                status, reason, PREVIOUS, 1, UUID.randomUUID(), null, null, null, false);
        return new RetestItemView(item, run, quality, null, kind == RetestGradingKind.PLAN ? quality : null, null,
                null, null, null, 1, null);
    }

    private static RetestItemView first(String correctionStatus, BigDecimal correctionQuality) {
        RetestItem item = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "attempt",
                RetestGradingKind.FIRST, RetestItemStatus.DISPATCHED, null, null, null, null, UUID.randomUUID(), null,
                null, false);
        return new RetestItemView(item, null, null, null, null, correctionStatus, correctionQuality, null, null, 1,
                null);
    }
}
