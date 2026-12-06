package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeadlineFreezePropertiesTest {

    @Test
    void validValuesAreKept() {
        DeadlineFreezeProperties properties = new DeadlineFreezeProperties(Duration.ofSeconds(10),
                Duration.ofSeconds(30), 50, 20, Duration.ofMinutes(45));

        assertThat(properties.batchSize()).isEqualTo(50);
        assertThat(properties.maxBatchesPerRun()).isEqualTo(20);
        assertThat(properties.interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.maxDispatchAge()).isEqualTo(Duration.ofMinutes(45));
    }

    @Test
    void aNonPositiveDurationIsRefused() {
        assertThatThrownBy(() -> new DeadlineFreezeProperties(Duration.ZERO, Duration.ofSeconds(30), 50, 20,
                Duration.ofHours(1))).hasMessageContaining("initial-delay");
        assertThatThrownBy(() -> new DeadlineFreezeProperties(Duration.ofSeconds(1), Duration.ofSeconds(-1), 50, 20,
                Duration.ofHours(1))).hasMessageContaining("interval");
        assertThatThrownBy(() -> new DeadlineFreezeProperties(Duration.ofSeconds(1), null, 50, 20,
                Duration.ofHours(1))).hasMessageContaining("interval");
        assertThatThrownBy(() -> new DeadlineFreezeProperties(Duration.ofSeconds(1), Duration.ofSeconds(1), 50, 20,
                Duration.ZERO)).hasMessageContaining("max-dispatch-age");
    }

    @Test
    void aNonPositiveBatchSettingIsRefused() {
        assertThatThrownBy(() -> new DeadlineFreezeProperties(Duration.ofSeconds(1), Duration.ofSeconds(1), 0, 20,
                Duration.ofHours(1))).hasMessageContaining("batch-size");
        assertThatThrownBy(() -> new DeadlineFreezeProperties(Duration.ofSeconds(1), Duration.ofSeconds(1), 5, 0,
                Duration.ofHours(1))).hasMessageContaining("max-batches-per-run");
    }
}
