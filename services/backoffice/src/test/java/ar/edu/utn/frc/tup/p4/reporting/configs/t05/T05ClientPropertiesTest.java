package ar.edu.utn.frc.tup.p4.reporting.configs.t05;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binds T05ClientProperties from the REAL application.properties in src/main/resources (not the test copy),
 * so a default of the file that drifts away from the one of the class turns it red. It assumes the shell
 * running the tests does not export T05_SUMMARY_SCOPE.
 */
@Tag("unit")
@DisplayName("T05ClientProperties")
class T05ClientPropertiesTest {

    /** Scope of the service token for the course summary: plural, so it differs from the person permission. */
    private static final String SUMMARY_SCOPE = "practical-challenge.course-attempt-summaries.read";

    /** Context with the real configuration file. */
    private final ApplicationContextRunner realConfig = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(EnableT05Properties.class)
            .withPropertyValues("spring.config.location=optional:file:src/main/resources/");

    @Test
    @DisplayName("The summary scope of application.properties is the plural one and the one of the class")
    void summaryScope_realApplicationProperties_isThePluralScopeOfTheClassDefault() {
        // GIVEN / WHEN
        realConfig.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            String bound = context.getBean(T05ClientProperties.class).getSummaryScope();
            assertThat(bound).isEqualTo(SUMMARY_SCOPE);
            assertThat(bound).isEqualTo(new T05ClientProperties().getSummaryScope());
        });
    }

    @Test
    @DisplayName("T05_SUMMARY_SCOPE overrides the default of the file")
    void summaryScope_variableGiven_overridesTheDefault() {
        // GIVEN
        ApplicationContextRunner overridden = realConfig.withPropertyValues("T05_SUMMARY_SCOPE=other.scope.read");

        // WHEN
        overridden.run(context -> {
            // THEN
            assertThat(context.getBean(T05ClientProperties.class).getSummaryScope()).isEqualTo("other.scope.read");
        });
    }

    /** Registers only the T05 client settings in the test context. */
    @EnableConfigurationProperties(T05ClientProperties.class)
    static class EnableT05Properties {
    }
}
