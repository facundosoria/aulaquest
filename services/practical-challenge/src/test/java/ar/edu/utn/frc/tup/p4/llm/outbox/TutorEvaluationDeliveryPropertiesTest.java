package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import static org.assertj.core.api.Assertions.assertThat;

class TutorEvaluationDeliveryPropertiesTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    void readinessIsDisabledUnlessExplicitlyConfigured() {
        runner.run(context -> assertThat(context.getBean(TutorEvaluationDeliveryProperties.class)
                .notEvaluatedReady()).isFalse());
        runner.withPropertyValues("app.llm.evaluation-delivery.not-evaluated-ready=true")
                .run(context -> assertThat(context.getBean(TutorEvaluationDeliveryProperties.class)
                        .notEvaluatedReady()).isTrue());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TutorEvaluationDeliveryProperties.class)
    static class Config {
    }
}
