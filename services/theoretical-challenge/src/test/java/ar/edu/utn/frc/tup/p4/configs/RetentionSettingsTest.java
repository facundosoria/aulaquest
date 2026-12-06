package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU19 / D13 - El plazo de retencion y el tope de lote se validan al arrancar: un valor invalido
 * frena el servicio nombrando la property, en vez de anonimizar con una regla rota.
 */
class RetentionSettingsTest {

    @Test
    @DisplayName("D13 - el plazo y el tope por defecto son validos")
    void theDefaultValuesAreAccepted() {
        final RetentionSettings settings = new RetentionSettings(5, 500);

        assertThat(settings.anonymizationYears()).isEqualTo(5);
        assertThat(settings.anonymizationMaxBatch()).isEqualTo(500);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -5})
    @DisplayName("D13 - un plazo que no es positivo frena el arranque nombrando la property")
    void aNonPositiveRetentionIsRejected(final int years) {
        assertThatThrownBy(() -> new RetentionSettings(years, 500))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.retention.anonymization-years");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("HU19 - un tope de lote que no es positivo frena el arranque nombrando la property")
    void aNonPositiveBatchIsRejected(final int maxBatch) {
        assertThatThrownBy(() -> new RetentionSettings(5, maxBatch))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.retention.anonymization-max-batch");
    }
}
