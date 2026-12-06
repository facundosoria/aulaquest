package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assistant.application.WorkspaceContext;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Feeds the real output of {@link ConfiguredChallengeEnvironmentAdapter} into the workspace context, so a renamed
 * key of the version 2 stack (alias, component, runner_profile, ports, preview, depends_on) fails here instead of
 * silently emptying the prompt block.
 */
class WorkspaceContextProducerTest {

    @Test
    void theProductionShapeStackProducesAFullBlock() {
        String block = WorkspaceContext.of(ComponentStackDesktopContractTest.productionShapeStack()).orElseThrow();

        assertThat(block).contains("- api: BACKEND, maven, HTTP service at http://api:8080")
                .contains("- web: FRONTEND, node, dev server at http://web:")
                .contains("- csharp-backend-aspnetco: BACKEND, dotnet, HTTP service at http://csharp-backend-aspnetco:")
                .contains("- javascript-backend: BACKEND, node, console program")
                .contains("- API tab:").contains("- Preview window:").contains("- Terminal:");
        assertThat(block).doesNotContain("sha256").doesNotContain("/workspace");
    }

    @Test
    void twoBackendsOfTheSameRunnerGetEachTheirOwnAddressAndTheSharedRunnerRule() {
        String block = WorkspaceContext.of(ComponentStackDesktopContractTest.stackOf("two-java-backends.json", null))
                .orElseThrow();

        assertThat(block.lines().filter(line -> line.contains("HTTP service at http://"))).hasSize(2);
        assertThat(block).contains("tpi-run <id> -- <command>");
    }
}
