package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Closing metrics on a {@link SimpleMeterRegistry} (Task-8417): auctions
 * processed by outcome and the lag from {@code ends_at} to the closing, with
 * the outcome as the only tag.
 */
@DisplayName("Expired auction closing metrics (Task-8417)")
class AuctionClosureMetricsTest {

    private SimpleMeterRegistry registry;
    private AuctionClosureMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new AuctionClosureMetrics(registry);
    }

    @ParameterizedTest
    @EnumSource(AuctionClosureMetrics.Result.class)
    void constructor_should_registerEveryOutcomeAtZero(AuctionClosureMetrics.Result result) {
        assertThat(processed(result)).isZero();
    }

    @Test
    void recordClosure_should_countTheOutcome_and_timeTheLagFromTheEnd() {
        metrics.recordClosure(new AuctionClosureWriter.Closure(AuctionClosureWriter.Outcome.DESERTED,
                Duration.ofSeconds(42)));
        metrics.recordClosure(new AuctionClosureWriter.Closure(AuctionClosureWriter.Outcome.EVALUATING_WINNER,
                Duration.ofSeconds(3)));
        metrics.recordClosure(new AuctionClosureWriter.Closure(AuctionClosureWriter.Outcome.DESERTED,
                Duration.ofSeconds(18)));

        assertThat(processed(AuctionClosureMetrics.Result.DESERTED)).isEqualTo(2.0);
        assertThat(processed(AuctionClosureMetrics.Result.EVALUATING_WINNER)).isEqualTo(1.0);
        Timer deserted = lag(AuctionClosureMetrics.Result.DESERTED);
        assertThat(deserted.count()).isEqualTo(2);
        assertThat(deserted.totalTime(TimeUnit.SECONDS)).isEqualTo(60.0);
        assertThat(deserted.max(TimeUnit.SECONDS)).isEqualTo(42.0);
        assertThat(lag(AuctionClosureMetrics.Result.EVALUATING_WINNER).totalTime(TimeUnit.SECONDS)).isEqualTo(3.0);
    }

    @Test
    void recordClosure_should_countASkip_withoutTimingIt() {
        metrics.recordClosure(new AuctionClosureWriter.Closure(AuctionClosureWriter.Outcome.SKIPPED, Duration.ZERO));

        assertThat(processed(AuctionClosureMetrics.Result.SKIPPED)).isEqualTo(1.0);
        assertThat(registry.find(AuctionClosureMetrics.LAG_METRIC)
                .tag(AuctionClosureMetrics.OUTCOME_TAG, "SKIPPED").timer()).isNull();
    }

    @Test
    void conflictsAndFailures_should_beCountedApart() {
        metrics.recordConflict();
        metrics.recordFailure();
        metrics.recordFailure();

        assertThat(processed(AuctionClosureMetrics.Result.CONFLICT)).isEqualTo(1.0);
        assertThat(processed(AuctionClosureMetrics.Result.FAILED)).isEqualTo(2.0);
    }

    @Test
    void meters_should_carryOnlyTheOutcomeTag() {
        metrics.recordClosure(new AuctionClosureWriter.Closure(AuctionClosureWriter.Outcome.DESERTED,
                Duration.ofSeconds(1)));

        assertThat(registry.getMeters()).isNotEmpty().allSatisfy(meter -> assertThat(meter.getId().getTags())
                .extracting(Tag::getKey).containsExactly(AuctionClosureMetrics.OUTCOME_TAG));
        assertThat(registry.getMeters()).extracting(meter -> meter.getId().getName()).containsOnly(
                AuctionClosureMetrics.PROCESSED_METRIC, AuctionClosureMetrics.LAG_METRIC);
        assertThat(registry.getMeters()).extracting(Meter::getId)
                .extracting(id -> id.getTag(AuctionClosureMetrics.OUTCOME_TAG))
                .containsOnly("DESERTED", "EVALUATING_WINNER", "SKIPPED", "CONFLICT", "FAILED");
    }

    private double processed(AuctionClosureMetrics.Result result) {
        return registry.get(AuctionClosureMetrics.PROCESSED_METRIC)
                .tag(AuctionClosureMetrics.OUTCOME_TAG, result.name()).counter().count();
    }

    private Timer lag(AuctionClosureMetrics.Result result) {
        return registry.get(AuctionClosureMetrics.LAG_METRIC)
                .tag(AuctionClosureMetrics.OUTCOME_TAG, result.name()).timer();
    }
}
