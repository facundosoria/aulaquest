package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Version 1 pairs one frontend in {@code frontend/} with a Java or C# console backend at the repository root. */
class V1ProjectionFrontendPairTest {

    private static Component backend(String technologyId, ExecutionMode mode) {
        return new Component("api", technologyId, technologyId, ExecutionFunction.BACKEND, mode, ".",
                List.of(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST)), List.of(), List.of(), null, null);
    }

    private static Component frontend(String technologyId, String root) {
        return new Component("web", technologyId, "node", ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER,
                root, List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(), null, null);
    }

    private static V1Projection project(Component... components) {
        return V1Projection.of(new CompositionDocument(2, 1, List.of(components)));
    }

    @ParameterizedTest
    @CsvSource({"java,angular,JAVA,ANGULAR", "java,javascript,JAVA,JAVASCRIPT", "java,typescript,JAVA,TYPESCRIPT",
            "csharp,angular,CSHARP,ANGULAR", "csharp,javascript,CSHARP,JAVASCRIPT",
            "csharp,typescript,CSHARP,TYPESCRIPT"})
    void aConsoleBackendAtTheRootWithOneFrontendInFrontendIsTheVersionOnePairOfItsLanguage(String backendId,
            String frontendId, ProgrammingLanguage language, FrontendKind kind) {
        V1Projection projection = project(backend(backendId, ExecutionMode.CONSOLE), frontend(frontendId, "frontend"));

        assertThat(projection).isEqualTo(new V1Projection(true, language, kind, null, null));
    }

    @Test
    void aCSharpPairIsRefusedWhenItsBackendRunsAsAnHttpService() {
        V1Projection projection = project(backend("csharp", ExecutionMode.HTTP_SERVICE),
                frontend("angular", "frontend"));

        assertThat(projection.compatible()).isFalse();
        assertThat(projection.language()).isNull();
    }

    @Test
    void aCSharpPairIsRefusedWhenTheFrontendIsNotInTheLegacyFolderOrThereAreTwo() {
        assertThat(project(backend("csharp", ExecutionMode.CONSOLE), frontend("angular", "web")).compatible())
                .isFalse();
        assertThat(project(backend("csharp", ExecutionMode.CONSOLE), frontend("angular", "frontend"),
                new Component("web-2", "javascript", "node", ExecutionFunction.FRONTEND,
                        ExecutionMode.BROWSER_DEV_SERVER, "frontend-2", List.of(), List.of(), List.of(), null, null))
                .compatible()).isFalse();
    }

    @Test
    void aJavaScriptBackendStillCannotPairWithAFrontend() {
        V1Projection projection = project(backend("javascript", ExecutionMode.CONSOLE),
                frontend("angular", "frontend"));

        assertThat(projection.compatible()).isFalse();
        assertThat(projection.reason()).isNotBlank();
    }

    @Test
    void aJavaHttpServicePairIsStillRefusedWithTheSameReason() {
        V1Projection projection = project(backend("java", ExecutionMode.HTTP_SERVICE),
                frontend("angular", "frontend"));

        assertThat(projection.compatible()).isFalse();
        assertThat(projection.reason()).isEqualTo("version 1 pairs one frontend only with a Java or C# project run as "
                + "tests and console, because its stack publishes no backend port");
    }
}
