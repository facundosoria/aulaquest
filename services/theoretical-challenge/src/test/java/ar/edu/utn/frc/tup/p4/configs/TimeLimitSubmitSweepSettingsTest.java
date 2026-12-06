package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU107-CA1 - HU102: la espera y el lote del barrido de entregas por vencimiento se validan al arrancar.
 */
class TimeLimitSubmitSweepSettingsTest {

    @Test
    @DisplayName("HU107-CA1 · HU102 · acepta una espera cero y un lote positivo")
    void acceptsZeroGrace() {
        final TimeLimitSubmitSweepSettings settings = new TimeLimitSubmitSweepSettings(Duration.ZERO, 10);

        assertThat(settings.grace()).isEqualTo(Duration.ZERO);
        assertThat(settings.batchSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("HU107-CA1 · HU102 · una espera nula o negativa se rechaza nombrando grace")
    void rejectsInvalidGrace() {
        assertThatThrownBy(() -> new TimeLimitSubmitSweepSettings(null, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("time-limit-sweep.grace");
        assertThatThrownBy(() -> new TimeLimitSubmitSweepSettings(Duration.ofSeconds(-1), 10))
                .hasMessageContaining("time-limit-sweep.grace");
    }

    @Test
    @DisplayName("HU107-CA1 · HU102 · un lote cero o negativo se rechaza nombrando batch-size")
    void rejectsNonPositiveBatch() {
        assertThatThrownBy(() -> new TimeLimitSubmitSweepSettings(Duration.ofSeconds(30), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("time-limit-sweep.batch-size");
        assertThatThrownBy(() -> new TimeLimitSubmitSweepSettings(Duration.ofSeconds(30), -5))
                .hasMessageContaining("time-limit-sweep.batch-size");
    }

    @Nested
    @DisplayName("configuracion")
    class Settings {

        @Test
        @DisplayName("se rechaza un margen negativo")
        void negativeGrace() {
            assertThatThrownBy(() -> new TimeLimitSubmitSweepSettings(Duration.ofSeconds(-1), 10))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("se rechaza un margen nulo")
        void nullGrace() {
            assertThatThrownBy(() -> new TimeLimitSubmitSweepSettings(null, 10))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @ParameterizedTest(name = "se rechaza el tamano de lote {0}")
        @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
        void nonPositiveBatch(final int batch) {
            assertThatThrownBy(() -> new TimeLimitSubmitSweepSettings(Duration.ZERO, batch))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("margen cero y lote de uno son la configuracion minima valida")
        void minimum() {
            final TimeLimitSubmitSweepSettings settings = new TimeLimitSubmitSweepSettings(Duration.ZERO, 1);
            assertThat(settings.grace()).isZero();
            assertThat(settings.batchSize()).isEqualTo(1);
        }
    }
}
