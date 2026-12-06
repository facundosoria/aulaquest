package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoEnvironmentPostProcessorTest {

    private final DemoEnvironmentPostProcessor processor = new DemoEnvironmentPostProcessor();

    private final SpringApplication application = new SpringApplication();

    @Test
    void theDemoIsBoundToLoopbackEvenIfTheEnvironmentAsksForAnotherAddress() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DemoMode.PROPERTY, "true")
                .withProperty("server.address", "0.0.0.0");

        processor.postProcessEnvironment(environment, application);

        assertThat(environment.getProperty("server.address"))
                .isEqualTo(InetAddress.getLoopbackAddress().getHostAddress());
        assertThat(environment.getProperty("app.events.kafka.enabled")).isEqualTo("false");
    }

    @Test
    void withTheFlagOffNothingIsOverridden() {
        MockEnvironment environment = new MockEnvironment().withProperty("server.address", "0.0.0.0");

        processor.postProcessEnvironment(environment, application);

        assertThat(environment.getProperty("server.address")).isEqualTo("0.0.0.0");
        assertThat(environment.getProperty("app.events.kafka.enabled")).isNull();
    }

    @Test
    void theDemoForcesTheNoopMotorModeWhenNoneIsConfigured() {
        MockEnvironment environment = new MockEnvironment().withProperty(DemoMode.PROPERTY, "true");

        processor.postProcessEnvironment(environment, application);

        assertThat(environment.getProperty("app.motor.verification.mode")).isEqualTo("noop");
    }

    @Test
    void anExplicitHttpMotorModeSurvivesTheDemoOverrides() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DemoMode.PROPERTY, "true")
                .withProperty("app.motor.verification.mode", "http");

        processor.postProcessEnvironment(environment, application);

        assertThat(environment.getProperty("app.motor.verification.mode")).isEqualTo("http");
    }

    @Test
    void anEnvVarStyledHttpMotorModeSurvivesTheDemoOverrides() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DemoMode.PROPERTY, "true")
                .withProperty("MOTOR_VERIFICATION_MODE", "http");

        processor.postProcessEnvironment(environment, application);

        // The demo must not add its noop override: the relaxed env-var value wins.
        assertThat(environment.containsProperty("app.motor.verification.mode")).isFalse();
    }

    @Test
    void theProdProfileRefusesTheDemo() {
        MockEnvironment environment = new MockEnvironment().withProperty(DemoMode.PROPERTY, "true");
        environment.setActiveProfiles("prod");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class);
    }

    @org.junit.jupiter.api.Test
    void demoProvidesTheJavascriptBaseWithoutEnablingTheLanguage() {
        var environment = new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.demo.enabled", "true");
        new DemoEnvironmentPostProcessor().postProcessEnvironment(environment,
                new org.springframework.boot.SpringApplication());
        org.assertj.core.api.Assertions.assertThat(environment.getProperty(
                "app.toolchain.javascript.base-template-repository")).isEqualTo("demo://git/base-template-javascript");
        org.assertj.core.api.Assertions.assertThat(environment.getProperty("app.toolchain.javascript.enabled")).isNull();
        // The demo supplies a complete pair: its own fake commit, never the production pin.
        org.assertj.core.api.Assertions.assertThat(environment.getProperty(
                "app.toolchain.javascript.base-template-commit-sha")).isEqualTo("d330000000000000000000000000000000000000");
        org.assertj.core.api.Assertions.assertThat(ToolchainProperties.from(environment)
                .baseTemplate(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT).incomplete()).isFalse();
    }

}
