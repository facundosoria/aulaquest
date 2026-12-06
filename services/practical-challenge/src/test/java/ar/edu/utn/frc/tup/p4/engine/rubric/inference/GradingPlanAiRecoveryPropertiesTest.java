package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingPlanAiRecoveryPropertiesTest {

    @Test
    void theDefaultsAreTheAgreedTimeline() {
        var defaults = new Binder(new MapConfigurationPropertySource())
                .bindOrCreate("app.grading-plan.ai-recovery", GradingPlanAiRecoveryProperties.class);

        assertThat(defaults.resendAfter()).isEqualTo(Duration.ofMinutes(10));
        assertThat(defaults.provisionalAfter()).isEqualTo(Duration.ofMinutes(30));
        assertThat(defaults.backgroundDelays()).containsExactly(Duration.ofHours(1), Duration.ofHours(3),
                Duration.ofHours(6), Duration.ofHours(24));
    }

    @Test
    void aTimelineThatCouldLoopOrGoBackwardsIsRejected() {
        var minutes = Duration.ofMinutes(10);
        assertThatThrownBy(() -> new GradingPlanAiRecoveryProperties(Duration.ZERO, minutes, List.of(minutes)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("resendAfter");
        assertThatThrownBy(() -> new GradingPlanAiRecoveryProperties(minutes, Duration.ofSeconds(-1), List.of(minutes)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("provisionalAfter");
        assertThatThrownBy(() -> new GradingPlanAiRecoveryProperties(minutes, minutes, List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("backgroundDelays");
        assertThatThrownBy(() -> new GradingPlanAiRecoveryProperties(minutes, minutes,
                List.of(Duration.ofHours(3), Duration.ofHours(1))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ascending");
        assertThatThrownBy(() -> new GradingPlanAiRecoveryProperties(minutes, minutes,
                List.of(Duration.ofHours(1), Duration.ofHours(1))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
