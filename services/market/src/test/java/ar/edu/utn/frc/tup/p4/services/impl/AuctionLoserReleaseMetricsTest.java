package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit coverage for {@link AuctionLoserReleaseMetrics} (US #8397, Task
 * #8419): every series exists at zero and the outcome is the only tag.
 */
@DisplayName("AuctionLoserReleaseMetrics")
class AuctionLoserReleaseMetricsTest {

    @Test
    @DisplayName("every dispatch and answer series is registered at zero, tagged only by outcome")
    void constructor_shouldRegisterEverySeriesAtZero() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new AuctionLoserReleaseMetrics(registry);

        assertThat(registry.getMeters()).hasSize(AuctionLoserReleaseMetrics.DispatchOutcome.values().length
                + AuctionLoserReleaseMetrics.AnswerOutcome.values().length);
        assertThat(registry.getMeters()).allSatisfy(meter -> {
            assertThat(meter.getId().getTags()).hasSize(1);
            assertThat(meter.getId().getTag(AuctionLoserReleaseMetrics.OUTCOME_TAG)).isNotNull();
        });
        assertThat(registry.getMeters()).extracting(Meter::getId).extracting(id -> id.getName())
                .containsOnly(AuctionLoserReleaseMetrics.DISPATCHED_METRIC,
                        AuctionLoserReleaseMetrics.ANSWERS_METRIC);
    }

    @Test
    @DisplayName("recordDispatch and recordAnswer increment only their own outcome")
    void record_shouldIncrementOnlyTheGivenOutcome() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuctionLoserReleaseMetrics metrics = new AuctionLoserReleaseMetrics(registry);

        metrics.recordDispatch(AuctionLoserReleaseMetrics.DispatchOutcome.DISPATCHED);
        metrics.recordAnswer(AuctionLoserReleaseMetrics.AnswerOutcome.CONFIRMED);
        metrics.recordAnswer(AuctionLoserReleaseMetrics.AnswerOutcome.CONFIRMED);

        assertThat(registry.get(AuctionLoserReleaseMetrics.DISPATCHED_METRIC).tag("outcome", "DISPATCHED")
                .counter().count()).isEqualTo(1);
        assertThat(registry.get(AuctionLoserReleaseMetrics.DISPATCHED_METRIC).tag("outcome", "SKIPPED")
                .counter().count()).isZero();
        assertThat(registry.get(AuctionLoserReleaseMetrics.ANSWERS_METRIC).tag("outcome", "CONFIRMED")
                .counter().count()).isEqualTo(2);
    }
}
