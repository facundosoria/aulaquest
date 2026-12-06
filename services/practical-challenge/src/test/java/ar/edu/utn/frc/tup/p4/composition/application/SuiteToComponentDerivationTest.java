package ar.edu.utn.frc.tup.p4.composition.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The edges of the derivation that a save through the workspace service does not reach: the exact bytes around the
 * block, and how a selector meets a path.
 */
class SuiteToComponentDerivationTest {

    private static final WorkspaceFile SELECTION = new WorkspaceFile("tests/composition-evaluation.json",
            "{\"composition_version\":2,\"selected_components\":[\"api-a\",\"web-ui\"],\"components\":[]}");

    private static final WorkspaceFile API_TEST = new WorkspaceFile(
            "tests/components/api-a/src/test/java/ej4/ABasic.java", "package ej4; class ABasic {}");

    private static final String ONE_SUITE = "suites:\n  - id: back\n    select: { classes: [ej4.ABasic] }\n";

    private static Optional<String> derive(String grading, WorkspaceFile... tests) {
        List<WorkspaceFile> files = new ArrayList<>(List.of(SELECTION,
                new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, grading)));
        files.addAll(List.of(tests));
        return SuiteToComponentDerivation.derive(files);
    }

    private static Optional<List<String>> declared(String evaluation) {
        return SuiteToComponentDerivation.declaredComponents(
                List.of(new WorkspaceFile("tests/composition-evaluation.json", evaluation)));
    }

    @Test
    void declaresTheComponentEntriesAndTheSelectedComponentsOnceEach() {
        assertThat(declared("{\"composition_version\":2,\"selected_components\":[\"api\",\"web\"],"
                + "\"components\":[{\"component_id\":\"web\",\"hidden_tests\":[]},"
                + "{\"component_id\":\"worker\",\"hidden_tests\":[]}]}")).contains(List.of("web", "worker", "api"));
    }

    @Test
    void aSupportComponentWithoutAnEntryIsNotDeclared() {
        assertThat(declared("{\"composition_version\":2,\"selected_components\":[\"api\"],"
                + "\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[]}]}")).contains(List.of("api"));
    }

    @Test
    void anAbsentUnreadableOrEmptyEvaluationDeclaresNothingKnown() {
        assertThat(SuiteToComponentDerivation.declaredComponents(List.of())).isEmpty();
        assertThat(declared("not json")).isEmpty();
        assertThat(declared("{\"composition_version\":2,\"components\":[]}")).isEmpty();
    }

    @Test
    void keepsTheLineEndingsOfTheFile() {
        String crlf = ONE_SUITE.replace("\n", "\r\n");

        assertThat(derive(crlf, API_TEST)).contains(crlf + "suite_to_component:\r\n  back: api-a\r\n");
    }

    @Test
    void addsTheMissingLastNewlineBeforeTheBlock() {
        String unterminated = ONE_SUITE.stripTrailing();

        assertThat(derive(unterminated, API_TEST)).contains(unterminated + "\nsuite_to_component:\n  back: api-a\n");
    }

    @Test
    void replacesAFlowStyleMapOnItsOwnLine() {
        assertThat(derive("suite_to_component: { back: web-ui }\n" + ONE_SUITE, API_TEST))
                .contains("suite_to_component:\n  back: api-a\n" + ONE_SUITE);
    }

    @Test
    void refusesAMapItCannotUpdateWithoutDamagingTheFile() {
        String multiline = "suite_to_component: { back: web-ui,\n}\n" + ONE_SUITE;

        assertThatThrownBy(() -> derive(multiline, API_TEST)).isInstanceOfSatisfying(
                GradingSuiteMappingException.class, refused -> assertThat(refused.code())
                        .isEqualTo(PracticalErrorCode.PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE));
    }

    @Test
    void quotesAnIdYamlWouldReadAsAnotherType() {
        String numeric = "suites:\n  - id: 2024\n    select: { classes: [ej4.ABasic] }\n"
                + "  - id: yes\n    select: { classes: [ej4.ABasic] }\n";

        assertThat(derive(numeric, API_TEST)).contains(numeric
                + "suite_to_component:\n  \"2024\": api-a\n  \"true\": api-a\n");
    }

    @Test
    void aNestedJavaClassBelongsToTheFileOfItsTopLevelClass() {
        String nested = "suites:\n  - id: back\n    select: { classes: [\"ej4.ABasic$Inner\"] }\n";

        assertThat(derive(nested, API_TEST)).contains(nested + "suite_to_component:\n  back: api-a\n");
    }

    @Test
    void aSelectorMatchesWholePathSegmentsOnly() {
        WorkspaceFile lookalike = new WorkspaceFile("tests/components/web-ui/src/xej4/ABasic.java", "class ABasic {}");

        assertThat(derive(ONE_SUITE, API_TEST, lookalike)).contains(ONE_SUITE + "suite_to_component:\n  back: api-a\n");
    }

    @Test
    void theSameClassInTwoFoldersMakesTheSuiteSpanThem() {
        WorkspaceFile copy = new WorkspaceFile("tests/components/web-ui/ej4/ABasic.java", "class ABasic {}");

        assertThatThrownBy(() -> derive(ONE_SUITE, API_TEST, copy)).isInstanceOfSatisfying(
                GradingSuiteMappingException.class, refused -> {
                    assertThat(refused.code()).isEqualTo(PracticalErrorCode.PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS);
                    assertThat(refused.getMessage()).contains("back", "tests/components/api-a/",
                            "tests/components/web-ui/");
                });
    }

    @Test
    void aMalformedGradingFileOrEvaluationIsLeftToTheValidatorsThatReadThem() {
        assertThat(derive("suites: [unclosed\n", API_TEST)).isEmpty();
        assertThat(derive("suites:\n  - name: no id\n", API_TEST)).isEmpty();
        assertThat(SuiteToComponentDerivation.derive(List.of(new WorkspaceFile(
                "tests/composition-evaluation.json", "not json"),
                new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, ONE_SUITE), API_TEST))).isEmpty();
    }

    @Test
    void aFileWithoutTheMapStaysUnchangedWhenThereIsNoGradingFile() {
        assertThat(SuiteToComponentDerivation.derive(List.of(SELECTION, API_TEST))).isEmpty();
    }
}
