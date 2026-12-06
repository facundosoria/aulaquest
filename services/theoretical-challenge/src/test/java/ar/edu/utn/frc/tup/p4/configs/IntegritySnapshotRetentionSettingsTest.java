package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU118 CA3 - El margen de retencion de las fotos y el lote del barrido se validan al arrancar: un valor
 * invalido frena el servicio nombrando la property, en vez de vaciar fotos con una regla rota.
 */
class IntegritySnapshotRetentionSettingsTest {

    @Test
    @DisplayName("HU118 CA3 - el margen y el lote por defecto son validos")
    void theDefaultValuesAreAccepted() {
        final IntegritySnapshotRetentionSettings settings = new IntegritySnapshotRetentionSettings(30, 200);

        assertThat(settings.integritySnapshotDays()).isEqualTo(30);
        assertThat(settings.integritySnapshotBatchSize()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -30})
    @DisplayName("HU118 CA3 - un margen que no es positivo frena el arranque nombrando la property")
    void aNonPositiveMarginIsRejected(final int days) {
        assertThatThrownBy(() -> new IntegritySnapshotRetentionSettings(days, 200))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.retention.integrity-snapshot-days");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("HU118 CA4 - un lote que no es positivo frena el arranque nombrando la property")
    void aNonPositiveBatchIsRejected(final int batchSize) {
        assertThatThrownBy(() -> new IntegritySnapshotRetentionSettings(30, batchSize))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.retention.integrity-snapshot-batch-size");
    }
}
