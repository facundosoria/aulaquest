package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SandboxModeGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class LocalNodeRunnerGuardTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(LocalNodeRunnerClient.class, LocalNodeRunnerWarning.class);

    @Test
    void disabledByDefaultAndAbsentInProdEvenIfRequested() {
        context.run(ctx -> assertThat(ctx).doesNotHaveBean(LocalNodeRunnerClient.class));
        context.withPropertyValues("spring.profiles.active=prod", "app.engine.local-node-runner.enabled=true")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(LocalNodeRunnerClient.class));
    }

    @Test
    void enabledOnlyOutsideProdAndWarnsAboutHostExecution(CapturedOutput output) {
        context.withPropertyValues("app.engine.local-node-runner.enabled=true").run(ctx -> {
            assertThat(ctx).hasSingleBean(LocalNodeRunnerClient.class);
            assertThat(output).contains("Local Node runner ACTIVE", "without isolation");
        });
    }

    @Test
    void prodRejectsTheNodeFlagEvenWithKafkaMode() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.engine.local-node-runner.enabled", "true");
        environment.setActiveProfiles("prod");
        assertThatThrownBy(() -> new SandboxModeGuard(environment, "kafka")).hasMessageContaining("cannot be enabled");
    }
}
