package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingRecoveryPropertiesTest {

    @Test
    void validSettingsAreKeptAsGiven() {
        var properties = properties(Duration.ofSeconds(15), Duration.ofSeconds(60), Duration.ofMinutes(10));

        assertThat(properties.reconcileDelay()).isEqualTo(Duration.ofHours(6));
        assertThat(properties.retryDelay()).isEqualTo(Duration.ofHours(6));
        assertThat(properties.pollDelay()).isEqualTo(Duration.ofSeconds(15));
        assertThat(properties.pollMaxDelay()).isEqualTo(Duration.ofSeconds(60));
        assertThat(properties.pollWindow()).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void defaultsRetryAndReconcileWellInsideTheExternalWindow() {
        var defaults = new org.springframework.boot.context.properties.bind.Binder(
                new org.springframework.boot.context.properties.source.MapConfigurationPropertySource())
                .bindOrCreate("app.engine.grading.recovery", GradingRecoveryProperties.class);

        assertThat(defaults.retryDelay()).isEqualTo(Duration.ofMinutes(2));
        assertThat(defaults.reconcileDelay()).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void nonPositivePollSettingsAreRejectedInsteadOfCreatingATightLoop() {
        assertThatThrownBy(() -> properties(Duration.ZERO, Duration.ofSeconds(60), Duration.ofMinutes(10)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pollDelay");
        assertThatThrownBy(() -> properties(Duration.ofSeconds(15), Duration.ofSeconds(-1), Duration.ofMinutes(10)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pollMaxDelay");
        assertThatThrownBy(() -> properties(Duration.ofSeconds(15), Duration.ofSeconds(60), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pollWindow");
    }

    @Test
    void theLongestPollWaitCannotBeShorterThanTheShortest() {
        assertThatThrownBy(() -> properties(Duration.ofSeconds(30), Duration.ofSeconds(10), Duration.ofMinutes(10)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pollMaxDelay");
    }

    private static GradingRecoveryProperties properties(Duration pollDelay, Duration pollMaxDelay, Duration pollWindow) {
        return new GradingRecoveryProperties(Duration.ofHours(6), Duration.ofHours(6), Duration.ofHours(24),
                pollDelay, pollMaxDelay, pollWindow);
    }
}
