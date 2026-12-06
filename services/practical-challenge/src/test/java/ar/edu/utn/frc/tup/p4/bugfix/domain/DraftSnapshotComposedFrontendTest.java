package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Java bug-fixing draft whose TypeScript frontend is graded too: the composition selects both components and each
 * keeps its hidden tests under its own {@code tests/components/<id>/}. The Java backend stays at the repository root,
 * as in every composite template, and the frontend in {@code frontend/}.
 */
class DraftSnapshotComposedFrontendTest {

    static final String COMPOSITION = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "java", "runtime_ref": "java", "function": "BACKEND",
               "mode": "CONSOLE", "root": ".", "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": []},
              {"id": "web", "technology_id": "typescript", "runtime_ref": "node", "function": "FRONTEND",
               "mode": "BROWSER_DEV_SERVER", "root": "frontend",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "typescript-frontend"}]}
            """;

    static final String EVALUATION = """
            {"composition_version": 2, "selected_components": ["api", "web"], "components": [
              {"component_id": "api", "source_root": ".", "hidden_tests": []},
              {"component_id": "web", "source_root": "frontend", "hidden_tests": []}]}
            """;

    static final String JAVA_HIDDEN = "tests/components/api/src/test/java/ar/edu/utn/hidden/GeneratedBugFixTest.java";

    static final String FRONTEND_HIDDEN = "tests/components/web/tests/hidden/price.test.ts";

    private static List<WorkspaceFile> draft(boolean javaHidden, boolean frontendHidden) {
        List<WorkspaceFile> files = new ArrayList<>(List.of(
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "package ar.edu.utn; class Main {}"),
                new WorkspaceFile("src/test/java/ar/edu/utn/visible/MainVisibleTest.java", "class MainVisibleTest {}"),
                new WorkspaceFile("frontend/package.json", "{}"),
                new WorkspaceFile("frontend/src/main.ts", "export const total = 1;"),
                new WorkspaceFile("frontend/visible/price.test.ts", "import { it } from 'vitest';"),
                new WorkspaceFile(".tpi/composition.json", COMPOSITION),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                new WorkspaceFile("tests/grading.yml", "suites: []")));
        if (javaHidden) {
            files.add(new WorkspaceFile(JAVA_HIDDEN, "package ar.edu.utn.hidden; class GeneratedBugFixTest {}"));
        }
        if (frontendHidden) {
            files.add(new WorkspaceFile(FRONTEND_HIDDEN, "import { it } from 'vitest';"));
        }
        return files;
    }

    @Test
    void bothComponentsContributeTheirPrivateSuitesUnderTheNamesTheRunnerReports() {
        DraftSnapshot snapshot = DraftSnapshot.of(draft(true, true));

        assertThat(snapshot.privateClasses()).containsExactly("ar.edu.utn.hidden.GeneratedBugFixTest",
                "tests/hidden/price.test.ts");
        assertThat(snapshot.problems()).isEmpty();
        assertThat(snapshot.misplacedTests()).isEmpty();
    }

    @Test
    void aPrivateTestInTheFrontendAloneIsEnough() {
        DraftSnapshot snapshot = DraftSnapshot.of(draft(false, true));

        assertThat(snapshot.privateClasses()).containsExactly("tests/hidden/price.test.ts");
        assertThat(snapshot.problems()).isEmpty();
    }

    @Test
    void aPrivateTestInTheBackendAloneIsEnough() {
        DraftSnapshot snapshot = DraftSnapshot.of(draft(true, false));

        assertThat(snapshot.privateClasses()).containsExactly("ar.edu.utn.hidden.GeneratedBugFixTest");
        assertThat(snapshot.problems()).isEmpty();
    }

    @Test
    void withoutAnyPrivateTestTheDraftIsIncomplete() {
        assertThat(DraftSnapshot.of(draft(false, false)).problems())
                .anyMatch(problem -> problem.contains("at least one private test"));
    }

    @Test
    void aFrontendCaseAndABackendCaseAreBothRecognizedAsPrivate() {
        List<String> suites = DraftSnapshot.of(draft(true, true)).privateClasses();

        assertThat(DraftSnapshot.isPrivateCase("tests/hidden/price.test.ts#total > adds the tax#0", suites)).isTrue();
        assertThat(DraftSnapshot.isPrivateCase("ar.edu.utn.hidden.GeneratedBugFixTest#sum", suites)).isTrue();
        assertThat(DraftSnapshot.isPrivateCase("visible/price.test.ts#total > shows#0", suites)).isFalse();
        assertThat(DraftSnapshot.isPrivateCase("ar.edu.utn.visible.MainVisibleTest#sum", suites)).isFalse();
    }

    @Test
    void aFrontendThatTheEvaluationDoesNotSelectContributesNoSuite() {
        List<WorkspaceFile> files = new ArrayList<>(draft(true, true));
        files.replaceAll(file -> file.path().equals("tests/composition-evaluation.json")
                ? new WorkspaceFile(file.path(), EVALUATION.replace("[\"api\", \"web\"]", "[\"api\"]")) : file);

        assertThat(DraftSnapshot.of(files).privateClasses()).containsExactly("ar.edu.utn.hidden.GeneratedBugFixTest");
    }

    @Test
    void aJavaHiddenTestOutsideTheComponentTreeOfAnEvaluatedDraftIsStillNotMisplacedAtTheLegacyRoot() {
        List<WorkspaceFile> files = new ArrayList<>(draft(false, true));
        files.add(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/LegacyTest.java", "class LegacyTest {}"));

        assertThat(DraftSnapshot.of(files).misplacedTests()).isEmpty();
    }

    @Test
    void theHiddenTestsOfADeclaredButUnselectedComponentAreReportedByComponent() {
        List<WorkspaceFile> files = new ArrayList<>(draft(true, true));
        files.replaceAll(file -> file.path().equals("tests/composition-evaluation.json")
                ? new WorkspaceFile(file.path(), EVALUATION.replace("[\"api\", \"web\"]", "[\"web\"]")) : file);

        DraftSnapshot snapshot = DraftSnapshot.of(files);

        assertThat(snapshot.testsOfUnselectedComponents()).containsOnlyKeys("api")
                .containsEntry("api", List.of(JAVA_HIDDEN));
    }

    @Test
    void aParentSegmentOrAnUndeclaredComponentIsNeverReportedAsUnselected() {
        List<WorkspaceFile> files = new ArrayList<>(draft(true, true));
        files.replaceAll(file -> file.path().equals("tests/composition-evaluation.json")
                ? new WorkspaceFile(file.path(), EVALUATION.replace("[\"api\", \"web\"]", "[\"web\"]")) : file);
        files.add(new WorkspaceFile("tests/components/api/../x/EvilTest.java", "class EvilTest {}"));
        files.add(new WorkspaceFile("tests/components/ghost/src/test/java/GhostTest.java", "class GhostTest {}"));

        DraftSnapshot snapshot = DraftSnapshot.of(files);

        assertThat(snapshot.testsOfUnselectedComponents()).containsOnlyKeys("api");
        assertThat(snapshot.misplacedTests()).contains("tests/components/api/../x/EvilTest.java",
                "tests/components/ghost/src/test/java/GhostTest.java");
    }

    @Test
    void withoutAReadableEvaluationNothingIsReportedAsUnselected() {
        List<WorkspaceFile> files = new ArrayList<>(draft(true, true));
        files.removeIf(file -> file.path().equals("tests/composition-evaluation.json"));

        assertThat(DraftSnapshot.of(files).testsOfUnselectedComponents()).isEmpty();
    }
}
