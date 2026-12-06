package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RootComponentMoveTest {

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[{\"component_id\":\"api\",\"source_root\":\".\",\"hidden_tests\":["
            + "{\"id\":\"h1\",\"task\":\"test\",\"path\":\"tests/src/test/java/ar/Hidden.java\"}]}]}";

    private static final String COMPOSITION = ComponentScaffoldPlanner.write(new CompositionDocument(2, 1, List.of(
            new Component("api", "java", "java-21", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, ".",
                    List.of(new Task("test", TaskKind.TEST)), List.of(), List.of(), null, null),
            new Component("web", "typescript", "node-22", ExecutionFunction.FRONTEND, ExecutionMode.CONSOLE,
                    "components/web", List.of(new Task("test", TaskKind.TEST)), List.of(), List.of(), null, null))));

    private static RootComponentMove.Applied apply(List<WorkspaceFile> saved, Set<String> extraPaths) {
        Set<String> paths = new HashSet<>(extraPaths);
        saved.forEach(file -> paths.add(file.path()));
        return RootComponentMove.apply(List.of(new WorkspaceFile(CompositionDocument.PATH, COMPOSITION)), EVALUATION,
                new RootComponentMove.Tree(saved, Map.of(), paths));
    }

    private static List<WorkspaceFile> project() {
        return List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/Main.java", "class Main {}"),
                new WorkspaceFile("tests/src/test/java/ar/Hidden.java", "class Hidden {}"));
    }

    @Test
    void theHiddenTestPathsOfTheEvaluationFollowTheFilesTheyNameToTheirNewFolder() {
        RootComponentMove.Applied applied = apply(project(), Set.of());

        assertThat(applied.diagnostics()).isEmpty();
        assertThat(applied.files()).extracting(WorkspaceFile::path)
                .contains("components/api/pom.xml", "tests/components/api/src/test/java/ar/Hidden.java");
        String evaluation = applied.files().stream().filter(file -> EvaluationDocument.PATH.equals(file.path()))
                .findFirst().orElseThrow().content().replace(" ", "");
        assertThat(evaluation).contains("\"source_root\":\"components/api\"")
                .contains("tests/components/api/src/test/java/ar/Hidden.java")
                .doesNotContain("\"tests/src/test/java/ar/Hidden.java\"");
    }

    @Test
    void aBinaryFileStaysWhereItIsAndTheMoveStillGoesThroughWithAWarning() {
        List<WorkspaceFile> saved = new ArrayList<>(project());
        saved.add(new WorkspaceFile("lib/tool.jar", "PK\u0003\u0004�\u0000�"));
        saved.add(new WorkspaceFile("logo.png", "�PNG"));

        RootComponentMove.Applied applied = apply(saved, Set.of());

        assertThat(applied.diagnostics()).isEmpty();
        assertThat(applied.deletedPaths()).doesNotContain("lib/tool.jar", "logo.png")
                .contains("pom.xml", "src/main/java/ar/Main.java");
        assertThat(applied.files()).extracting(WorkspaceFile::path)
                .doesNotContain("components/api/lib/tool.jar", "components/api/logo.png");
        assertThat(applied.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.code()).isEqualTo(RootComponentMove.BINARY_LEFT);
            assertThat(warning.message()).contains("lib/tool.jar", "logo.png");
        });
    }

    @Test
    void aBinaryWithoutContentIsLeftInPlaceInsteadOfBlockingTheMove() {
        RootComponentMove.Applied applied = apply(project(), Set.of("docs/diagram.PNG"));

        assertThat(applied.diagnostics()).isEmpty();
        assertThat(applied.warnings()).singleElement()
                .satisfies(warning -> assertThat(warning.message()).contains("docs/diagram.PNG"));
    }

    @Test
    void aTextFileWithoutContentStillBlocksTheMove() {
        RootComponentMove.Applied applied = apply(project(), Set.of("src/Unsaved.java"));

        assertThat(applied.diagnostics()).singleElement()
                .satisfies(item -> assertThat(item.code()).isEqualTo(RootComponentMove.UNSAVED_FILES));
        assertThat(applied.warnings()).isEmpty();
    }
}
