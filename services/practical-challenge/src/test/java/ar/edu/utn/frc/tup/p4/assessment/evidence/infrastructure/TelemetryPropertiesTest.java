package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import java.time.Duration;
import java.util.Map;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.limits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelemetryPropertiesTest {
    @Test
    void bindsSafeDefaultsAndExplicitEnvironmentBudgets() {
        var source = new MapConfigurationPropertySource(Map.of("app.assessment.evidence.telemetry.max-series", "64"));
        assertThat(new Binder(source).bind("app.assessment.evidence.telemetry", Bindable.of(TelemetryProperties.class))
                .get()).isEqualTo(limits());
        var custom = new MapConfigurationPropertySource(Map.of("app.assessment.evidence.telemetry.clock-join-window", "PT3M",
                "app.assessment.evidence.telemetry.per-actor-concurrency", "1"));
        assertThat(new Binder(custom).bind("app.assessment.evidence.telemetry", Bindable.of(TelemetryProperties.class))
                .get().clockJoinWindow()).isEqualTo(Duration.ofMinutes(3));
    }

    @Test
    void rejectsZeroOverflowConcurrencyInversionAndInvalidJoinWindow() {
        assertThatThrownBy(() -> new TelemetryProperties(0, 50, 2000, 1000, 100, 20000, 6000, 2, 8, 2, 5,
                Duration.ofMinutes(2))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TelemetryProperties(Integer.MAX_VALUE, 50, 2000, 1000, 100, 20000, 6000, 2, 8, 2, 5,
                Duration.ofMinutes(2))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TelemetryProperties(64, 50, 2000, 1000, 100, 20000, 6000, 9, 8, 2, 5,
                Duration.ofMinutes(2))).isInstanceOf(IllegalArgumentException.class);
        for (Duration window : java.util.Arrays.asList(null, Duration.ZERO, Duration.ofSeconds(-1), Duration.ofMillis(1))) {
            assertThatThrownBy(() -> new TelemetryProperties(64, 50, 2000, 1000, 100, 20000, 6000, 2, 8, 2, 5, window))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
