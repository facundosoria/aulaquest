package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binds the launch script settings the way the application does: from nothing, from the shipped
 * {@code application.yml} (with its environment placeholders) and from malformed values, which must stop
 * the startup naming the setting.
 */
class LaunchScriptPropertiesBindingTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({LaunchScriptProperties.class, DesktopAppProperties.class})
    static class Wiring {
    }

    private final ApplicationContextRunner plain = new ApplicationContextRunner().withUserConfiguration(Wiring.class);

    private final ApplicationContextRunner withYaml = plain
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void withoutAnyPropertyTheDefaultsApply() {
        plain.run(context -> {
            assertThat(context).hasNotFailed();
            LaunchScriptProperties.RateLimit limit = context.getBean(LaunchScriptProperties.class).rateLimit();
            assertThat(limit.maxRequests()).isEqualTo(120);
            assertThat(limit.window()).isEqualTo(Duration.ofMinutes(1));
            assertThat(context.getBean(DesktopAppProperties.class).configuredLaunchScriptBaseUrl()).isEmpty();
        });
    }

    @Test
    void theShippedApplicationYmlKeepsTheSameDefaults() {
        withYaml.run(context -> {
            assertThat(context).hasNotFailed();
            LaunchScriptProperties.RateLimit limit = context.getBean(LaunchScriptProperties.class).rateLimit();
            assertThat(limit.maxRequests()).isEqualTo(120);
            assertThat(limit.window()).isEqualTo(Duration.ofMinutes(1));
            assertThat(context.getBean(DesktopAppProperties.class).configuredLaunchScriptBaseUrl()).isEmpty();
            assertThat(context.getBean(DesktopAppProperties.class).configuredImageRef()).isEmpty();
        });
    }

    @Test
    void theEnvironmentVariablesOfTheYmlOverrideTheDefaults() {
        withYaml.withPropertyValues(
                "ASSESSMENT_LAUNCH_SCRIPT_MAX_REQUESTS=7",
                "ASSESSMENT_LAUNCH_SCRIPT_WINDOW=PT30S",
                "ASSESSMENT_DESKTOP_LAUNCH_SCRIPT_BASE_URL=https://aulaquest.example.edu/").run(context -> {
                    assertThat(context).hasNotFailed();
                    LaunchScriptProperties.RateLimit limit = context.getBean(LaunchScriptProperties.class)
                            .rateLimit();
                    assertThat(limit.maxRequests()).isEqualTo(7);
                    assertThat(limit.window()).isEqualTo(Duration.ofSeconds(30));
                    assertThat(context.getBean(DesktopAppProperties.class).configuredLaunchScriptBaseUrl())
                            .contains("https://aulaquest.example.edu");
                });
    }

    @Test
    void aMalformedBaseUrlFromTheEnvironmentStopsTheStartup() {
        withYaml.withPropertyValues("ASSESSMENT_DESKTOP_LAUNCH_SCRIPT_BASE_URL=http://insecure.example.edu")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(rootMessages(context.getStartupFailure()))
                            .contains("app.assessment.desktop.launch-script-base-url");
                });
        withYaml.withPropertyValues("ASSESSMENT_DESKTOP_LAUNCH_SCRIPT_BASE_URL=https://a.example.edu/x?y=1")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void aMalformedWindowOrLimitFromTheEnvironmentStopsTheStartup() {
        withYaml.withPropertyValues("ASSESSMENT_LAUNCH_SCRIPT_WINDOW=soon").run(context ->
                assertThat(context).hasFailed());
        withYaml.withPropertyValues("ASSESSMENT_LAUNCH_SCRIPT_WINDOW=PT0S").run(context -> {
            assertThat(context).hasFailed();
            assertThat(rootMessages(context.getStartupFailure()))
                    .contains("app.assessment.launch-script.rate-limit.window");
        });
        withYaml.withPropertyValues("ASSESSMENT_LAUNCH_SCRIPT_MAX_REQUESTS=0").run(context -> {
            assertThat(context).hasFailed();
            assertThat(rootMessages(context.getStartupFailure()))
                    .contains("app.assessment.launch-script.rate-limit.max-requests");
        });
    }

    private static String rootMessages(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append('\n');
        }
        return messages.toString();
    }
}
