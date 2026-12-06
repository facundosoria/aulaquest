package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The small rules of the retest domain: how a grade moves, what grade a run proposes, and the state of a
 * new item.
 */
class RetestDomainTest {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    @Test
    void aGradeRisesFallsStaysOrIsUnknown() {
        assertThat(RetestChange.of(new BigDecimal("50.00"), new BigDecimal("60.00"))).isEqualTo(RetestChange.UP);
        assertThat(RetestChange.of(new BigDecimal("50.00"), new BigDecimal("40.00"))).isEqualTo(RetestChange.DOWN);
        assertThat(RetestChange.of(new BigDecimal("50.0"), new BigDecimal("50.00"))).isEqualTo(RetestChange.SAME);
        assertThat(RetestChange.of(null, new BigDecimal("50.00"))).isEqualTo(RetestChange.UNKNOWN);
        assertThat(RetestChange.of(new BigDecimal("50.00"), null)).isEqualTo(RetestChange.UNKNOWN);
    }

    @Test
    void aRunThatDoesNotCompileProposesZeroAndAnErroredOrPendingRunProposesNothing() {
        RetestItem item = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), ORGANIZATION, "attempt", RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED, null, new BigDecimal("50.00"), 1, UUID.randomUUID(), null, null, null, false);

        RetestItemView broken = new RetestItemView(item, RegradeStatus.NO_COMPILE, null, null, null, null, null, null);
        assertThat(broken.proposedQuality()).isEqualByComparingTo("0.00");
        assertThat(broken.hasProposal()).isTrue();
        assertThat(broken.change()).isEqualTo(RetestChange.DOWN);
        for (RegradeStatus status : new RegradeStatus[] {RegradeStatus.ERROR, RegradeStatus.PENDING, null}) {
            RetestItemView view = new RetestItemView(item, status, new BigDecimal("90.00"), "RUNNER_FAILED", null, null, null, null);
            assertThat(view.proposedQuality()).isNull();
            assertThat(view.hasProposal()).isFalse();
            assertThat(view.change()).isEqualTo(RetestChange.UNKNOWN);
        }
    }

    @Test
    void anItemThatWaitsForTheAuthorizationHasNoProposalAndAnUnknownChange() {
        RetestItem item = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), ORGANIZATION, "attempt",
                RetestGradingKind.PLAN, RetestItemStatus.DISPATCHED, null, new BigDecimal("70.27"), 1,
                UUID.randomUUID(), null, null, null, false);
        RetestItemView waiting = new RetestItemView(item, RegradeStatus.COMPLETED, null, null,
                new BigDecimal("70.27"), null, null,
                new AiReinference(AiReinference.State.AWAITING_AUTHORIZATION, 1));

        assertThat(waiting.proposedQuality()).as("the published grade is not the proposal while the AI is pending")
                .isNull();
        assertThat(waiting.hasProposal()).isFalse();
        assertThat(waiting.change()).isEqualTo(RetestChange.UNKNOWN);
    }

    @Test
    void theFirstGradeOfAnAttemptWithNoneComesFromTheStateOfItsCorrection() {
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, "challenge", "b".repeat(40), "reason", "professor-1", NOW, "key", "hash", RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, null, null);
        RetestItem item = RetestItem.queuedFirst(batch, "attempt");

        RetestItemView graded = new RetestItemView(item, null, null, null, null, "COMPLETED", new BigDecimal("77.00"), null);
        assertThat(graded.proposedQuality()).isEqualByComparingTo("77.00");
        assertThat(graded.change()).isEqualTo(RetestChange.NEW);
        assertThat(graded.isFirstGraded()).isTrue();
        assertThat(graded.isFirstGradeFailed()).isFalse();

        RetestItemView broken = new RetestItemView(item, null, null, null, null, "NO_COMPILE", null, null);
        assertThat(broken.proposedQuality()).isEqualByComparingTo("0.00");
        assertThat(broken.isFirstGraded()).isTrue();

        RetestItemView failed = new RetestItemView(item, null, null, null, null, "ERROR", null, null);
        assertThat(failed.isFirstGradeFailed()).isTrue();
        assertThat(failed.hasProposal()).isFalse();
        assertThat(failed.change()).isEqualTo(RetestChange.UNKNOWN);

        RetestItemView evaluating = new RetestItemView(item, null, null, null, null, "PARTIAL", null, null);
        assertThat(evaluating.proposedQuality()).isNull();
        assertThat(evaluating.isFirstGraded()).isFalse();
        assertThat(evaluating.isFirstGradeFailed()).isFalse();
        assertThat(item.previousQuality()).isNull();
        assertThat(item.gradingKind()).isEqualTo(RetestGradingKind.FIRST);
    }

    @Test
    void aNewItemIsQueuedWithTheGradeItHasNowOrSkippedWithItsReason() {
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, "challenge", "b".repeat(40), "reason", "professor-1", NOW, "key", "hash", RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, null, null);

        RetestItem queued = RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, new BigDecimal("70.00"), 2);
        RetestItem skipped = RetestItem.skipped(batch, "attempt-b", RetestGradingKind.ENGINE, RetestReasonCode.NOT_GRADED);

        assertThat(queued.status()).isEqualTo(RetestItemStatus.QUEUED);
        assertThat(queued.organizationId()).isEqualTo(ORGANIZATION);
        assertThat(queued.previousQuality()).isEqualByComparingTo("70.00");
        assertThat(queued.previousRevision()).isEqualTo(2);
        assertThat(skipped.status()).isEqualTo(RetestItemStatus.SKIPPED);
        assertThat(skipped.reasonCode()).isEqualTo(RetestReasonCode.NOT_GRADED);
        assertThat(skipped.previousQuality()).isNull();
        assertThat(batch.isConfirmed()).isFalse();
    }
}
