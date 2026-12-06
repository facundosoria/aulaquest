package ar.edu.utn.frc.tup.p4.bugfix.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class DraftPathClassifierTest {

    @ParameterizedTest
    @ValueSource(strings = {"tests/grading.yml", "Tests/src/test/java/ar/edu/utn/hidden/CalcTest.java",
            "src/test/java/ar/edu/utn/visible/CalcTest.java", "module/src/test/java/CalcTest.java",
            "src\\test\\java\\CalcTest.java", "src/tests/CalcTest.java", "src/main/java/CalcTests.java"})
    void classifiesCanonicalTestLayoutsAsTestInputs(String path) {
        assertThat(DraftPathClassifier.isTestInput(path)).isTrue();
        assertThat(DraftPathClassifier.isProductionJava(path)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/main/java/com/acme/tests/Main.java", "src/main/java/tests/Util.java",
            "src/main/java/ar/edu/utn/Main.java", "pom.xml"})
    void keepsProductionPathsOutOfTestInputs(String path) {
        assertThat(DraftPathClassifier.isTestInput(path)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/main/java/com/acme/tests/Main.java", "src/main/java/ar/edu/utn/Main.java"})
    void treatsProductionJavaAsCompilable(String path) {
        assertThat(DraftPathClassifier.isProductionJava(path)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"README.md", "pom.xml"})
    @NullSource
    void ignoresNonJavaAndMissingPaths(String path) {
        assertThat(DraftPathClassifier.isProductionJava(path)).isFalse();
    }
}
