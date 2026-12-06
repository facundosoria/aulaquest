package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU107-CA1 - HU91: los valores de las sugerencias se validan al arrancar, nombrando la property.
 */
class CorrectionSuggestionSettingsTest {

    private static final Duration GIVE_UP = Duration.ofHours(1);

    private static final Duration RETRY = Duration.ofMinutes(5);

    @Test
    @DisplayName("HU107-CA1 · HU91 · acepta valores positivos y los conserva")
    void keepsValidValues() {
        final CorrectionSuggestionSettings settings = new CorrectionSuggestionSettings(20, GIVE_UP, RETRY, 3);

        assertThat(settings.sweepBatchSize()).isEqualTo(20);
        assertThat(settings.giveUpAfter()).isEqualTo(GIVE_UP);
        assertThat(settings.retryDelay()).isEqualTo(RETRY);
    }

    @Test
    @DisplayName("HU107-CA1 · HU91 · un lote cero o negativo frena el arranque nombrando sweep-batch-size")
    void rejectsNonPositiveBatch() {
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(0, GIVE_UP, RETRY, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sweep-batch-size");
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(-1, GIVE_UP, RETRY, 3))
                .hasMessageContaining("sweep-batch-size");
    }

    @Test
    @DisplayName("HU107-CA1 · HU91 · give-up-after nulo, cero o negativo se rechaza")
    void rejectsInvalidGiveUp() {
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(1, null, RETRY, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("give-up-after");
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(1, Duration.ZERO, RETRY, 3))
                .hasMessageContaining("give-up-after");
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(1, Duration.ofSeconds(-1), RETRY, 3))
                .hasMessageContaining("give-up-after");
    }

    @Test
    @DisplayName("HU107-CA1 · HU91 · retry-delay nulo, cero o negativo se rechaza")
    void rejectsInvalidRetryDelay() {
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(1, GIVE_UP, null, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("retry-delay");
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(1, GIVE_UP, Duration.ZERO, 3))
                .hasMessageContaining("retry-delay");
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(1, GIVE_UP, Duration.ofSeconds(-1), 3))
                .hasMessageContaining("retry-delay");
    }

    @Test
    @DisplayName("Re-analisis: el tope de re-analisis por respuesta tiene que ser positivo")
    void rejectsANonPositiveReanalysisLimit() {
        assertThat(new CorrectionSuggestionSettings(1, GIVE_UP, RETRY, 3).maxReanalyses()).isEqualTo(3);
        assertThatThrownBy(() -> new CorrectionSuggestionSettings(1, GIVE_UP, RETRY, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-reanalyses");
    }
}
