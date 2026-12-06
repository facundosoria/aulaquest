package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.DraftGradingValidator;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class LocalDraftSimulationConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(LocalDraftGradingValidator.class, LocalBugFixPreviewRunner.class)
            .withBean(RunnerClient.class, () -> mock(RunnerClient.class))
            .withBean(InstructorTestFilesProvider.class, () -> mock(InstructorTestFilesProvider.class));

    @Test
    void defaultLocalModeProvidesSimulationWithoutGatewayDependencies() {
        context.run(app -> {
            assertThat(app).hasSingleBean(LocalDraftGradingValidator.class)
                    .hasSingleBean(LocalBugFixPreviewRunner.class);
            app.getBean(DraftGradingValidator.class).validate("simulated grading");
        });
    }

    @Test
    void productionCannotEnableSimulationEvenWhenModeIsLocal() {
        context.withPropertyValues("spring.profiles.active=prod", "app.engine.sandbox.mode=local")
                .run(app -> assertThat(app).doesNotHaveBean(LocalDraftGradingValidator.class)
                        .doesNotHaveBean(LocalBugFixPreviewRunner.class));
    }

    @Test
    void kafkaModeDoesNotProvideSimulation() {
        context.withPropertyValues("app.engine.sandbox.mode=kafka")
                .run(app -> assertThat(app).doesNotHaveBean(LocalDraftGradingValidator.class)
                        .doesNotHaveBean(LocalBugFixPreviewRunner.class));
    }
}
