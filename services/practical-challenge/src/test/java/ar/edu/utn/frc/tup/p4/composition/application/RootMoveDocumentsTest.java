package ar.edu.utn.frc.tup.p4.composition.application;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RootMoveDocumentsTest {

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\",\"web\"],"
            + "\"components\":[{\"component_id\":\"api\",\"source_root\":\".\",\"hidden_tests\":["
            + "{\"id\":\"h1\",\"task\":\"test\",\"path\":\"tests/src/test/java/ar/A.java\"},"
            + "{\"id\":\"h2\",\"task\":\"test\",\"path\":\"tests/src/test/java/ar/B.java\"}]},"
            + "{\"component_id\":\"web\",\"source_root\":\"components/web\",\"hidden_tests\":["
            + "{\"id\":\"w1\",\"task\":\"test\",\"path\":\"tests/components/web/tests/hidden/a.test.ts\"}]}]}";

    @Test
    void everyHiddenTestPathOfTheMovedComponentIsRewrittenAsItsFileMoves() {
        Map<String, String> moves = Map.of(
                "tests/src/test/java/ar/A.java", "tests/components/api/src/test/java/ar/A.java",
                "tests/src/test/java/ar/B.java", "tests/components/api/src/test/java/ar/B.java");

        String text = RootMoveDocuments.evaluationWith(EVALUATION, "api", "components/api", moves::get)
                .orElseThrow().replace(" ", "");

        assertThat(text).contains("\"source_root\":\"components/api\"")
                .contains("tests/components/api/src/test/java/ar/A.java")
                .contains("tests/components/api/src/test/java/ar/B.java")
                .doesNotContain("\"tests/src/test/java/ar/A.java\"")
                .doesNotContain("\"tests/src/test/java/ar/B.java\"");
    }

    @Test
    void aHiddenTestWhoseFileDoesNotMoveKeepsItsPathAndTheOtherComponentsAreUntouched() {
        String text = RootMoveDocuments.evaluationWith(EVALUATION, "api", "components/api",
                path -> path.endsWith("A.java") ? "tests/components/api/src/test/java/ar/A.java" : null)
                .orElseThrow().replace(" ", "");

        assertThat(text).contains("tests/components/api/src/test/java/ar/A.java")
                .contains("\"tests/src/test/java/ar/B.java\"")
                .contains("tests/components/web/tests/hidden/a.test.ts")
                .contains("\"source_root\":\"components/web\"");
    }

    @Test
    void anEmptyHiddenTestsListStillGetsItsSourceRootRewritten() {
        String empty = "{\"composition_version\":2,\"selected_components\":[\"api\"],\"components\":["
                + "{\"component_id\":\"api\",\"source_root\":\".\",\"hidden_tests\":[]}]}";

        assertThat(RootMoveDocuments.evaluationWith(empty, "api", "components/api", path -> null)
                .orElseThrow().replace(" ", ""))
                .contains("\"source_root\":\"components/api\"");
    }

    @Test
    void anAbsentEvaluationChangesNothing() {
        assertThat(RootMoveDocuments.evaluationWith(null, "api", "components/api", path -> null)).isEmpty();
        assertThat(RootMoveDocuments.evaluationWith(" ", "api", "components/api", path -> null)).isEmpty();
    }
}
