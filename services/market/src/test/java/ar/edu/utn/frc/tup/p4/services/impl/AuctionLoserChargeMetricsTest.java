package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit coverage for {@link AuctionLoserChargeMetrics} (DEC-048): every answer
 * series exists at zero and the outcome is the only tag.
 */
@DisplayName("AuctionLoserChargeMetrics")
class AuctionLoserChargeMetricsTest {

    @Test
    @DisplayName("every answer series is registered at zero, tagged only by outcome")
    void constructor_shouldRegisterEverySeriesAtZero() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new AuctionLoserChargeMetrics(registry);

        assertThat(registry.getMeters()).hasSize(AuctionLoserChargeMetrics.AnswerOutcome.values().length);
        assertThat(registry.getMeters()).allSatisfy(meter -> {
            assertThat(meter.getId().getName()).isEqualTo(AuctionLoserChargeMetrics.ANSWERS_METRIC);
            assertThat(meter.getId().getTags()).hasSize(1);
            assertThat(meter.getId().getTag(AuctionLoserChargeMetrics.OUTCOME_TAG)).isNotNull();
        });
        assertThat(registry.getMeters()).extracting(Meter::getId)
                .allSatisfy(id -> assertThat(registry.get(id.getName()).tags(id.getTags()).counter().count())
                        .isZero());
    }

    @Test
    @DisplayName("recordAnswer increments only its own outcome")
    void recordAnswer_shouldIncrementOnlyTheGivenOutcome() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuctionLoserChargeMetrics metrics = new AuctionLoserChargeMetrics(registry);

        metrics.recordAnswer(AuctionLoserChargeMetrics.AnswerOutcome.CONFIRMED);
        metrics.recordAnswer(AuctionLoserChargeMetrics.AnswerOutcome.CONFIRMED);

        assertThat(registry.get(AuctionLoserChargeMetrics.ANSWERS_METRIC).tag("outcome", "CONFIRMED")
                .counter().count()).isEqualTo(2);
        assertThat(registry.get(AuctionLoserChargeMetrics.ANSWERS_METRIC).tag("outcome", "REJECTED")
                .counter().count()).isZero();
    }
}
