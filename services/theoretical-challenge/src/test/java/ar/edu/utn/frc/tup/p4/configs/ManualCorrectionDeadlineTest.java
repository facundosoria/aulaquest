package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU82 (#7974) - El plazo de correccion manual se configura con properties validadas al
 * arrancar: un valor invalido frena el servicio nombrando la property, en vez de vencer
 * correcciones con una regla rota.
 */
class ManualCorrectionDeadlineTest {

    private static final Instant DELIVERED = Instant.parse("2026-10-09T18:00:00Z");

    private static final ManualCorrectionDeadline DEFAULTS =
            new ManualCorrectionDeadline(Duration.ofHours(1), Duration.ofHours(12), 200);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class);

    @Test
    @DisplayName("HU82 #7974 - las properties se leen con sus nombres y tipos")
    void thePropertiesAreBound() {
        runner.withPropertyValues(
                        "app.correction.manual-deadline.margin=PT30M",
                        "app.correction.manual-deadline.due-soon=PT6H",
                        "app.correction.manual-deadline.sweep-batch-size=50")
                .run(context -> assertThat(context.getBean(ManualCorrectionDeadline.class))
                        .isEqualTo(new ManualCorrectionDeadline(Duration.ofMinutes(30), Duration.ofHours(6), 50)));
    }

    @Test
    @DisplayName("HU82 #7974 - un valor invalido frena el arranque nombrando la property")
    void anInvalidValueStopsTheStartup() {
        runner.withPropertyValues(
                        "app.correction.manual-deadline.margin=PT-1H",
                        "app.correction.manual-deadline.due-soon=PT12H",
                        "app.correction.manual-deadline.sweep-batch-size=200")
                .run(context -> assertThat(context).getFailure()
                        .rootCause().hasMessageContaining("app.correction.manual-deadline.margin"));
    }

    @Test
    @DisplayName("HU82 #7974 - un margen negativo o nulo se rechaza")
    void aNegativeOrMissingMarginIsRejected() {
        assertThatThrownBy(() -> new ManualCorrectionDeadline(Duration.ofMinutes(-1), Duration.ofHours(12), 200))
                .hasMessageContaining("app.correction.manual-deadline.margin");
        assertThatThrownBy(() -> new ManualCorrectionDeadline(null, Duration.ofHours(12), 200))
                .hasMessageContaining("app.correction.manual-deadline.margin");
    }

    @Test
    @DisplayName("HU82 #7974 - el aviso de proximidad tiene que ser positivo")
    void aNonPositiveDueSoonIsRejected() {
        assertThatThrownBy(() -> new ManualCorrectionDeadline(Duration.ZERO, Duration.ZERO, 200))
                .hasMessageContaining("app.correction.manual-deadline.due-soon");
        assertThatThrownBy(() -> new ManualCorrectionDeadline(Duration.ZERO, null, 200))
                .hasMessageContaining("app.correction.manual-deadline.due-soon");
    }

    /**
     * @param batch un lote que no es positivo
     */
    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("HU82 #7974 - un lote del barrido que no es positivo se rechaza")
    void aNonPositiveBatchIsRejected(final int batch) {
        assertThatThrownBy(() -> new ManualCorrectionDeadline(Duration.ZERO, Duration.ofHours(12), batch))
                .hasMessageContaining("app.correction.manual-deadline.sweep-batch-size");
    }

    @Test
    @DisplayName("HU82 CA1 - sin plazo persistido de Engine se rechaza el cálculo")
    void withoutEngineHoursItIsRejected() {
        assertThatThrownBy(() -> DEFAULTS.dueAt(DELIVERED, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("correction_deadline_hours");
    }

    @Test
    @DisplayName("HU82 CA1 - con plazo del motor vence a esas horas menos el margen")
    void withEngineHoursItUsesThem() {
        assertThat(DEFAULTS.dueAt(DELIVERED, 24)).isEqualTo(Instant.parse("2026-10-10T17:00:00Z"));
    }

    @Test
    @DisplayName("HU82 CA1 - un margen que no entra en el plazo del motor no se descuenta")
    void aMarginLongerThanTheWindowIsNotApplied() {
        assertThat(DEFAULTS.dueAt(DELIVERED, 1)).isEqualTo(Instant.parse("2026-10-09T19:00:00Z"));
    }

    @Test
    @DisplayName("HU82 CA4 - vence pronto si vence dentro del aviso; sin vencimiento, nunca")
    void dueSoonIsWithinTheNoticeWindow() {
        final Instant now = Instant.parse("2026-10-12T06:00:00Z");

        assertThat(DEFAULTS.isDueSoon(Instant.parse("2026-10-12T17:00:00Z"), now)).isTrue();
        assertThat(DEFAULTS.isDueSoon(Instant.parse("2026-10-12T18:00:00Z"), now)).isFalse();
        assertThat(DEFAULTS.isDueSoon(null, now)).isFalse();
    }

    /** Solo registra el record, como lo hace el escaneo de la aplicacion. */
    @Configuration
    @EnableConfigurationProperties(ManualCorrectionDeadline.class)
    static class Binding {
    }
}
