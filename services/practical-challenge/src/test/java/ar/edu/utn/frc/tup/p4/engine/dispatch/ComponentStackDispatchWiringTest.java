package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackConfiguration;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * The Spring wiring of the stack decision: the constructor Spring chooses must resolve the contract of the
 * deployment, not fall back to "no contract". A silent fallback would send no profile and disable the guard,
 * which no unit test of the explicit constructors can see.
 */
class ComponentStackDispatchWiringTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(WebStackConfiguration.class, ComponentStackDispatch.class)
            .withBean(WebStackProperties.class, WebStackProperties::new)
            .withBean(PracticalTechnologyCatalogService.class,
                    () -> mock(PracticalTechnologyCatalogService.class))
            .withBean(WorkspaceService.class, () -> mock(WorkspaceService.class));

    @Test
    void springWiresTheAvailabilityServiceSoTheContractAndTheGuardAreNotSilentlyDisabled() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(ComponentStackDispatch.class);
            ComponentStackDispatch dispatch = context.getBean(ComponentStackDispatch.class);

            assertThat(dispatch.isWebChallenge("spring-boot")).isTrue();
            assertThat(dispatch.webStackProfileOf("spring-boot")).contains("java21-spring");
            assertThat(dispatch.wouldGradeAWebChallengeAsAConsole("spring-boot", List.of(), "java21-spring"))
                    .isTrue();
            assertThat(dispatch.wouldGradeAWebChallengeAsAConsole("spring-boot",
                    List.of(new ComponentStack("api", "spring-boot")), "java21-spring")).isFalse();
        });
    }
}
