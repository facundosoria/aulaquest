package ar.edu.utn.frc.tup.p4.llm.evaluation;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class AiEvaluationPropertiesBindingTest {
    @Test
    void bindsTheConfiguredReviewTimeout() {
        var source = new MapConfigurationPropertySource(Map.of(
                "app.llm.evaluation.under-review-timeout", "PT48H"));

        AiEvaluationProperties properties = new Binder(source)
                .bind("app.llm.evaluation", AiEvaluationProperties.class).get();

        assertThat(properties.underReviewTimeout()).isEqualTo(Duration.ofHours(48));
        assertThat(properties.pendingTimeout()).isEqualTo(Duration.ofHours(24));
    }
}
