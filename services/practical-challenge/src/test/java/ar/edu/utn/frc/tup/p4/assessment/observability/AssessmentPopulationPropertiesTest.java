package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import static org.assertj.core.api.Assertions.assertThat;

class AssessmentPopulationPropertiesTest {
    /** Exercises the actual constructor binding seam. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    void bindsDocumentedDefaultsAndExplicitOverrides() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            AssessmentPopulationProperties properties = context.getBean(AssessmentPopulationProperties.class);
            assertThat(properties.populationInterval()).isEqualTo(Duration.ofSeconds(10));
            assertThat(properties.dispatchOverdueAfter()).isEqualTo(Duration.ofMinutes(10));
        });
        runner.withPropertyValues("app.assessment.observability.population-interval=PT15S",
                "app.assessment.observability.dispatch-overdue-after=PT3M").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(AssessmentPopulationProperties.class).populationInterval())
                            .isEqualTo(Duration.ofSeconds(15));
                    assertThat(context.getBean(AssessmentPopulationProperties.class).dispatchOverdueAfter())
                            .isEqualTo(Duration.ofMinutes(3));
                });
    }

    @Test
    void rejectsInvalidEmptyZeroNegativeAndSubMillisecondIntervalsAtBinding() {
        for (String field : new String[]{"population-interval", "dispatch-overdue-after"}) {
            for (String value : new String[]{"", "broken", "PT0S", "-PT1S", "PT0.000001S"}) {
                runner.withPropertyValues("app.assessment.observability." + field + "=" + value).run(context ->
                        assertThat(context).hasFailed());
            }
        }
    }

    /** Minimal binder configuration. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AssessmentPopulationProperties.class)
    static class Config {
    }
}
