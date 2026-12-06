package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit coverage for {@link AuctionWinnerSettlementMetrics} (US #8397, Task #8418): every series
 * exists at zero and the only tags are the bounded outcome and, for the
 * answers, the winner step.
 */
@DisplayName("AuctionWinnerSettlementMetrics")
class AuctionWinnerSettlementMetricsTest {

    @Test
    @DisplayName("every start and answer series is registered at zero with bounded tags only")
    void constructor_shouldRegisterEverySeriesAtZero() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new AuctionWinnerSettlementMetrics(registry);

        assertThat(registry.getMeters()).hasSize(AuctionWinnerSettlementMetrics.StartOutcome.values().length
                + 2 * AuctionWinnerSettlementMetrics.AnswerOutcome.values().length);
        assertThat(registry.getMeters()).allSatisfy(meter -> {
            assertThat(meter.getId().getTag(AuctionWinnerSettlementMetrics.OUTCOME_TAG)).isNotNull();
            assertThat(meter.getId().getTags()).hasSizeBetween(1, 2);
        });
        assertThat(registry.getMeters()).extracting(Meter::getId).extracting(id -> id.getName())
                .containsOnly(AuctionWinnerSettlementMetrics.STARTED_METRIC,
                        AuctionWinnerSettlementMetrics.ANSWERS_METRIC);
        assertThat(registry.find(AuctionWinnerSettlementMetrics.ANSWERS_METRIC).meters())
                .extracting(meter -> meter.getId().getTag(AuctionWinnerSettlementMetrics.STEP_TAG))
                .containsOnly("LEDGER_CONFIRM", "ITEM_CREDIT");
    }

    @Test
    @DisplayName("recordStart and recordAnswer increment only their own series")
    void record_shouldIncrementOnlyTheGivenSeries() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuctionWinnerSettlementMetrics metrics = new AuctionWinnerSettlementMetrics(registry);

        metrics.recordStart(AuctionWinnerSettlementMetrics.StartOutcome.STARTED);
        metrics.recordAnswer(AuctionSettlementStepType.LEDGER_CONFIRM,
                AuctionWinnerSettlementMetrics.AnswerOutcome.CONFIRMED);
        metrics.recordAnswer(AuctionSettlementStepType.LEDGER_CONFIRM,
                AuctionWinnerSettlementMetrics.AnswerOutcome.CONFIRMED);

        assertThat(registry.get(AuctionWinnerSettlementMetrics.STARTED_METRIC).tag("outcome", "STARTED")
                .counter().count()).isEqualTo(1);
        assertThat(registry.get(AuctionWinnerSettlementMetrics.STARTED_METRIC).tag("outcome", "SKIPPED")
                .counter().count()).isZero();
        assertThat(registry.get(AuctionWinnerSettlementMetrics.ANSWERS_METRIC).tag("step", "LEDGER_CONFIRM")
                .tag("outcome", "CONFIRMED").counter().count()).isEqualTo(2);
        assertThat(registry.get(AuctionWinnerSettlementMetrics.ANSWERS_METRIC).tag("step", "ITEM_CREDIT")
                .tag("outcome", "CONFIRMED").counter().count()).isZero();
    }

    @Test
    @DisplayName("an answer for a step that is not a winner step is refused")
    void recordAnswer_shouldRefuseALoserReleaseStep() {
        AuctionWinnerSettlementMetrics metrics = new AuctionWinnerSettlementMetrics(new SimpleMeterRegistry());

        assertThatThrownBy(() -> metrics.recordAnswer(AuctionSettlementStepType.LOSER_RELEASE,
                AuctionWinnerSettlementMetrics.AnswerOutcome.IGNORED)).isInstanceOf(IllegalArgumentException.class);
    }
}
