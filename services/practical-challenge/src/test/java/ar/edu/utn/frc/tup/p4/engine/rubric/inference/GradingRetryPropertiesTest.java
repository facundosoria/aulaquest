package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingRetryPropertiesTest {

    private final GradingRetryProperties properties = new GradingRetryProperties(3,
            List.of(Duration.ofSeconds(30), Duration.ofMinutes(2)));

    @Test
    void theDefaultsAllowFiveCallsInTotalWithAGrowingWait() {
        var defaults = new org.springframework.boot.context.properties.bind.Binder(
                new org.springframework.boot.context.properties.source.MapConfigurationPropertySource())
                .bindOrCreate("app.engine.grading.retry", GradingRetryProperties.class);

        assertThat(defaults.maxAttempts()).isEqualTo(5);
        assertThat(defaults.delays()).containsExactly(Duration.ofSeconds(30), Duration.ofMinutes(2),
                Duration.ofMinutes(5), Duration.ofMinutes(15));
        assertThat(defaults.canRetry(4)).isTrue();
        assertThat(defaults.canRetry(5)).isFalse();
    }

    @Test
    void threeCallsInTotalMeansTwoRetries() {
        assertThat(properties.canRetry(1)).isTrue();
        assertThat(properties.canRetry(2)).isTrue();
        assertThat(properties.canRetry(3)).isFalse();
    }

    @Test
    void theWaitGrowsAndTheLastOneRepeatsPastTheList() {
        assertThat(properties.delayAfter(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.delayAfter(2)).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.delayAfter(7)).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.delayAfter(0)).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void aBudgetThatCouldLoopOrSendImmediatelyIsRejected() {
        assertThatThrownBy(() -> new GradingRetryProperties(0, List.of(Duration.ofSeconds(1))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GradingRetryProperties(2, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GradingRetryProperties(2, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GradingRetryProperties(2, List.of(Duration.ZERO)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GradingRetryProperties(2, List.of(Duration.ofSeconds(-1))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSingleAttemptBudgetDisablesTheRetry() {
        assertThat(new GradingRetryProperties(1, List.of(Duration.ofSeconds(30))).canRetry(1)).isFalse();
    }

    @Test
    void theFirstAttemptKeepsTheLedgerIdentityAndLaterOnesGetTheirOwnStableOne() {
        UUID id = UUID.randomUUID();

        assertThat(GradingWireRequest.wireInferenceId(id, 1)).isEqualTo(id);
        assertThat(GradingWireRequest.wireInferenceId(id, 0)).isEqualTo(id);
        var second = GradingWireRequest.wireInferenceId(id, 2);
        var third = GradingWireRequest.wireInferenceId(id, 3);
        assertThat(second).isNotEqualTo(id).isNotEqualTo(third)
                .isEqualTo(GradingWireRequest.wireInferenceId(id, 2));
        assertThat(GradingWireRequest.wireInferenceId(UUID.randomUUID(), 2)).isNotEqualTo(second);
    }
}
