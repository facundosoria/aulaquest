package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The persisted RUN argv Desktop starts each server component with. */
class ComponentRunCommandTest {

    @Test
    void aDefaultViteDevServerBindsTheContainerInterfaceAndTheAdvertisedPortWithoutMovingToAnother() {
        List<String> expected = List.of("npm", "start", "--", "--host", "0.0.0.0", "--port", "5173",
                "--strictPort");

        assertThat(ComponentRunCommand.of("javascript", ExecutionMode.BROWSER_DEV_SERVER, 5173)).isEqualTo(expected);
        assertThat(ComponentRunCommand.of("typescript", ExecutionMode.BROWSER_DEV_SERVER, 5173)).isEqualTo(expected);
    }

    @Test
    void theDevServerPortIsTheAdvertisedOneNotAHardcodedDefault() {
        assertThat(ComponentRunCommand.of("typescript", ExecutionMode.BROWSER_DEV_SERVER, 3000))
                .containsSubsequence("--port", "3000");
    }

    @Test
    void angularKeepsItsOwnHostAndPortArguments() {
        assertThat(ComponentRunCommand.of("angular", ExecutionMode.BROWSER_DEV_SERVER, 4200))
                .containsExactly("npm", "start", "--", "--host", "0.0.0.0", "--port", "4200");
    }

    @Test
    void aConsoleComponentOrAnUnknownTechnologyHasNoServerCommand() {
        assertThat(ComponentRunCommand.of("javascript", ExecutionMode.CONSOLE, 5173)).isEmpty();
        assertThat(ComponentRunCommand.of("cobol", ExecutionMode.BROWSER_DEV_SERVER, 5173)).isEmpty();
        assertThat(ComponentRunCommand.of(null, ExecutionMode.BROWSER_DEV_SERVER, 5173)).isEmpty();
    }
}
