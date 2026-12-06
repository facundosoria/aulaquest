package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** The template of a web stack is placed under the folder of its component, never over the draft. */
class StackTemplateScaffoldTest {

    private static final List<WorkspaceFile> TEMPLATE = List.of(new WorkspaceFile("src/main/App.java", "class App {}"),
            new WorkspaceFile("pom.xml", "<project/>"));

    private static final List<WorkspaceFile> WITH_EXAMPLES = List.of(new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("examples/src/main/java/ExampleController.java", "class Example {}"),
            new WorkspaceFile("examples/../escape.txt", "x"));

    @Test
    void theExamplesFolderIsCopiedAtItsStrippedPathsOnlyWhenAsked() {
        StackTemplateScaffold.Result off = StackTemplateScaffold.place("components/api", WITH_EXAMPLES, Set.of(),
                List.of("pom.xml"));
        StackTemplateScaffold.Result on = StackTemplateScaffold.place("components/api", WITH_EXAMPLES, Set.of(),
                List.of("pom.xml"), true);

        assertThat(off.files()).extracting(WorkspaceFile::path).containsExactly("components/api/pom.xml");
        assertThat(on.files()).extracting(WorkspaceFile::path).containsExactly("components/api/pom.xml",
                "components/api/src/main/java/ExampleController.java");
        assertThat(on.files().get(1).content()).isEqualTo("class Example {}");
    }

    @Test
    void aFrontendTemplateKeepsItsSubtreeAndLosesOnlyTheExamplesFolder() {
        List<WorkspaceFile> frontend = List.of(new WorkspaceFile("frontend/index.html", "<html/>"),
                new WorkspaceFile("frontend/examples/src/example-echo.ts", "export const x = 1;"));

        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/web", frontend,
                Set.of(), List.of("frontend/index.html"), true);

        assertThat(result.diagnostics()).isEmpty();
        assertThat(result.files()).extracting(WorkspaceFile::path)
                .containsExactly("components/web/frontend/index.html",
                        "components/web/frontend/src/example-echo.ts");
    }

    @Test
    void anExampleThatCollidesWithTheDraftIsRefusedNeverOverwritten() {
        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", WITH_EXAMPLES,
                Set.of("components/api/src/main/java/ExampleController.java"), List.of("pom.xml"), true);

        assertThat(result.files()).isEmpty();
        assertThat(result.diagnostics()).extracting(ScaffoldDiagnostic::code).containsExactly("PATH_EXISTS");
    }

    @Test
    void aDeeperExamplesPackageIsOrdinaryCodeAndIsNeverMistakenForTheStagingFolder() {
        List<WorkspaceFile> template = List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/com/acme/examples/ReportExample.java", "class R {}"),
                new WorkspaceFile("examples/src/main/java/ExampleController.java", "class Example {}"));

        StackTemplateScaffold.Result off = StackTemplateScaffold.place("components/api", template, Set.of(),
                List.of("pom.xml"));
        StackTemplateScaffold.Result on = StackTemplateScaffold.place("components/api", template, Set.of(),
                List.of("pom.xml"), true);

        assertThat(off.files()).extracting(WorkspaceFile::path).containsExactly("components/api/pom.xml",
                "components/api/src/main/java/com/acme/examples/ReportExample.java");
        assertThat(on.files()).extracting(WorkspaceFile::path).containsExactly("components/api/pom.xml",
                "components/api/src/main/java/ExampleController.java",
                "components/api/src/main/java/com/acme/examples/ReportExample.java");
    }

    @Test
    void anExampleThatMirrorsAPrivatePathIsNeverDelivered() {
        List<WorkspaceFile> template = List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("examples/tests/HiddenGradingTest.java", "class Hidden {}"),
                new WorkspaceFile("examples/grading.yml", "schemaVersion: 1"),
                new WorkspaceFile("examples/src/main/java/ExampleController.java", "class Example {}"));

        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", template, Set.of(),
                List.of("pom.xml"), true);

        assertThat(result.files()).extracting(WorkspaceFile::path).containsExactly("components/api/pom.xml",
                "components/api/src/main/java/ExampleController.java");
    }
    @Test
    void everyTemplateFileMovesUnderTheComponentFolderSortedByPath() {
        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", TEMPLATE, Set.of(),
                List.of("pom.xml"));

        assertThat(result.diagnostics()).isEmpty();
        assertThat(result.files()).extracting(WorkspaceFile::path)
                .containsExactly("components/api/pom.xml", "components/api/src/main/App.java");
        assertThat(result.files().get(0).content()).isEqualTo("<project/>");
    }

    @Test
    void aTemplateWithoutTheFilesOfItsLayoutIsRefused() {
        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", TEMPLATE, Set.of(),
                List.of("pom.xml", "mvnw"));

        assertThat(result.files()).isEmpty();
        assertThat(result.diagnostics()).extracting(ScaffoldDiagnostic::code)
                .containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(result.diagnostics().get(0).message()).contains("mvnw");
    }

    @Test
    void aFileThatAlreadyExistsInTheDraftIsNeverOverwritten() {
        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", TEMPLATE,
                Set.of("components/api/pom.xml"), List.of());

        assertThat(result.files()).isEmpty();
        assertThat(result.diagnostics()).extracting(ScaffoldDiagnostic::code).containsExactly("PATH_EXISTS");
    }

    @Test
    void anEmptyTemplateIsRefusedInsteadOfProposingNothing() {
        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", List.of(), Set.of(),
                List.of());

        assertThat(result.diagnostics()).extracting(ScaffoldDiagnostic::code)
                .containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
    }

    @Test
    void aPathThatEscapesTheFolderIsDroppedNotPlaced() {
        List<WorkspaceFile> template = List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("../outside.txt", "x"), new WorkspaceFile("/abs.txt", "x"));

        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", template, Set.of(),
                List.of());

        assertThat(result.files()).extracting(WorkspaceFile::path).containsExactly("components/api/pom.xml");
    }

    @Test
    void aCollisionWithTheDraftIgnoresCase() {
        List<WorkspaceFile> template = List.of(new WorkspaceFile("README.md", "x"));

        StackTemplateScaffold.Result result = StackTemplateScaffold.place("components/api", template,
                Set.of("Components/Api/readme.md"), List.of());

        assertThat(result.files()).isEmpty();
        assertThat(result.diagnostics()).extracting(ScaffoldDiagnostic::code).containsExactly("PATH_EXISTS");
    }
}
