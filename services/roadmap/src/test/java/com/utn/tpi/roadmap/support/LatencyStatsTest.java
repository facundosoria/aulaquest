package com.utn.tpi.roadmap.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class LatencyStatsTest {

    @Test
    @DisplayName("sin muestras no hay percentil")
    void anEmptyListHasNoPercentile() {
        assertThatThrownBy(() -> LatencyStats.percentile(new double[0], 95))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Sin muestras");
    }

    @Test
    @DisplayName("el percentil debe estar entre 0 y 100")
    void thePercentileMustBeBetweenZeroAndOneHundred() {
        assertThatThrownBy(() -> LatencyStats.percentile(new double[] {1}, -0.1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LatencyStats.percentile(new double[] {1}, 100.1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("con una sola muestra todos los percentiles son esa muestra")
    void aSingleSampleIsEveryPercentile() {
        assertThat(LatencyStats.percentile(new double[] {7.5}, 0)).isEqualTo(7.5);
        assertThat(LatencyStats.percentile(new double[] {7.5}, 95)).isEqualTo(7.5);
        assertThat(LatencyStats.percentile(new double[] {7.5}, 100)).isEqualTo(7.5);
    }

    @Test
    @DisplayName("interpola entre las dos muestras vecinas")
    void interpolatesBetweenNeighbours() {
        double[] samples = {10, 20};

        assertThat(LatencyStats.percentile(samples, 50)).isEqualTo(15);
        assertThat(LatencyStats.percentile(samples, 95)).isCloseTo(19.5, within(1e-9));
    }

    @Test
    @DisplayName("el P95 de 1 a 100 es 95,05 y los extremos son el mínimo y el máximo")
    void theNinetyFifthOfOneToOneHundredIsNinetyFivePointZeroFive() {
        double[] samples = LongStream.rangeClosed(1, 100).asDoubleStream().toArray();

        assertThat(LatencyStats.percentile(samples, 95)).isCloseTo(95.05, within(1e-9));
        assertThat(LatencyStats.percentile(samples, 0)).isEqualTo(1);
        assertThat(LatencyStats.percentile(samples, 100)).isEqualTo(100);
    }

    @Test
    @DisplayName("no depende del orden de entrada ni lo modifica")
    void doesNotDependOnTheOrderNorChangeIt() {
        double[] shuffled = {30, 10, 50, 20, 40};

        assertThat(LatencyStats.percentile(shuffled, 50)).isEqualTo(30);
        assertThat(shuffled).containsExactly(30, 10, 50, 20, 40);
    }

    @Test
    @DisplayName("resume en milisegundos a partir de nanosegundos y lo imprime con punto decimal")
    void summarizesNanosecondsAsMilliseconds() {
        long[] nanos = LongStream.rangeClosed(1, 100).map(ms -> ms * 1_000_000L).toArray();

        LatencyStats.Summary summary = LatencyStats.summarize(nanos);

        assertThat(summary.count()).isEqualTo(100);
        assertThat(summary.p50()).isCloseTo(50.5, within(1e-9));
        assertThat(summary.p95()).isCloseTo(95.05, within(1e-9));
        assertThat(summary.max()).isEqualTo(100);
        assertThat(summary.line()).isEqualTo("n=100 p50=50.50 ms p95=95.05 ms p99=99.01 ms max=100.00 ms");
    }
}
