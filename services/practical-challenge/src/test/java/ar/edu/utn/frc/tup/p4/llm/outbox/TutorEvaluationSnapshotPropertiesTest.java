package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class TutorEvaluationSnapshotPropertiesTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void defaultsToTheExistingContract() {
        runner.run(context -> assertThat(context.getBean(TutorEvaluationSnapshotProperties.class).enabled()).isFalse());
    }

    @Test
    void requiresAnExplicitOptIn() {
        runner.withPropertyValues("app.llm.evaluation-snapshot.enabled=true")
                .run(context -> assertThat(context.getBean(TutorEvaluationSnapshotProperties.class).enabled()).isTrue());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TutorEvaluationSnapshotProperties.class)
    static class TestConfiguration {
    }
}
