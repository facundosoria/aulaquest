package ar.edu.utn.frc.tup.p4.engine.kafka;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Binding of the sandbox client settings: the result schema is validated
 * while the properties bind, so a configuration typo fails the startup.
 */
class SandboxClientPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesOnly.class);

    @Configuration
    @EnableConfigurationProperties(SandboxClientProperties.class)
    static class PropertiesOnly {
    }

    @Test
    void bindsTheGradingJobSchemaByDefault() {
        runner.run(context -> assertThat(context.getBean(SandboxClientProperties.class).getResultSchema())
                .isEqualTo("grading-job"));
    }

    @Test
    void bindsTheLegacySchemaWhenItIsConfigured() {
        runner.withPropertyValues("app.engine.sandbox-client.result-schema=v1")
                .run(context -> assertThat(context.getBean(SandboxClientProperties.class).getResultSchema())
                        .isEqualTo("v1"));
    }

    @Test
    void rejectsAnUnknownSchemaAtStartup() {
        runner.withPropertyValues("app.engine.sandbox-client.result-schema=v3")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsAnUnknownSchemaOnTheSetter() {
        assertThatThrownBy(() -> new SandboxClientProperties().setResultSchema("v3"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("grading-job");
    }
}
