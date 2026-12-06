package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Issue #169 - La ventana de due_soon se valida al arrancar, nombrando la property. */
class CohortSummarySettingsTest {

    @Test
    @DisplayName("#169: una ventana positiva se acepta tal cual")
    void aPositiveWindowIsKept() {
        assertThat(new CohortSummarySettings(Duration.ofHours(48)).dueSoonWindow()).isEqualTo(Duration.ofHours(48));
    }

    /**
     * @param window una ventana que no sirve para contar vencimientos
     */
    @ParameterizedTest(name = "{0}")
    @NullSource
    @ValueSource(strings = {"PT0S", "-PT1H"})
    @DisplayName("#169: una ventana nula, cero o negativa frena el arranque nombrando la property")
    void anInvalidWindowIsRejected(final Duration window) {
        assertThatThrownBy(() -> new CohortSummarySettings(window))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.cohort-summary.due-soon-window");
    }
}
