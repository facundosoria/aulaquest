package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit coverage of the winner evaluation metrics (Task-8418): one counter
 * series per outcome, registered at zero, tagged by outcome only.
 */
@DisplayName("Winner evaluation metrics (Task-8418)")
class AuctionWinnerEvaluationMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AuctionWinnerEvaluationMetrics metrics = new AuctionWinnerEvaluationMetrics(registry);

    @Test
    void metrics_should_registerEveryOutcomeAtZero_taggedByOutcomeOnly() {
        assertThat(registry.getMeters()).hasSize(AuctionWinnerEvaluationMetrics.Result.values().length)
                .allSatisfy(meter -> {
                    assertThat(meter.getId().getName()).isEqualTo("market.auctions.winner_evaluation.processed");
                    assertThat(meter.getId().getTags()).extracting("key").containsExactly("outcome");
                });
        assertThat(registry.getMeters()).extracting(Meter::getId).extracting(id -> id.getTag("outcome"))
                .containsExactlyInAnyOrder("EVALUATED", "TIE_DRAWN", "SKIPPED", "CONFLICT", "FAILED");
        assertThat(count("EVALUATED")).isZero();
    }

    @Test
    void record_should_countEachWriterOutcome_conflictAndFailure() {
        metrics.record(AuctionWinnerEvaluationWriter.Outcome.EVALUATED);
        metrics.record(AuctionWinnerEvaluationWriter.Outcome.EVALUATED);
        metrics.record(AuctionWinnerEvaluationWriter.Outcome.TIE_DRAWN);
        metrics.record(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);
        metrics.record(AuctionWinnerEvaluationWriter.Outcome.NO_CONFIRMED_BIDS);
        metrics.recordConflict();
        metrics.recordFailure();

        assertThat(count("EVALUATED")).isEqualTo(2.0);
        assertThat(count("TIE_DRAWN")).isEqualTo(1.0);
        assertThat(count("SKIPPED")).isEqualTo(2.0);
        assertThat(count("CONFLICT")).isEqualTo(1.0);
        assertThat(count("FAILED")).isEqualTo(1.0);
    }

    private double count(String outcome) {
        return registry.get("market.auctions.winner_evaluation.processed").tag("outcome", outcome).counter().count();
    }
}
