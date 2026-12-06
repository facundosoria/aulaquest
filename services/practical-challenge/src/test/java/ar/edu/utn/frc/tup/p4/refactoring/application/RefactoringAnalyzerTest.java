package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicy;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringAnalyzerTest {

    private final RefactoringAnalyzer analyzer = new RefactoringAnalyzer(new StaticAnalyzerRegistry());

    @Test
    void computesMetricsOfTheJavaSourcesOnly() {
        Optional<RefactoringMetrics> metrics = analyzer.metrics(List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "class Main { int add(int a, int b) { if (a > b) { return a + b; } return b; } }"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("README.md", "# Statement")));

        assertThat(metrics).isPresent();
        assertThat(metrics.get().complexityScore()).isNotNull();
        assertThat(metrics.get().styleScore()).isNotNull();
    }

    @Test
    void aVisibleTestDoesNotChangeTheMetrics() {
        List<WorkspaceFile> starter = List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "class Main { int add(int a, int b) { return a + b; } }"));

        Optional<RefactoringMetrics> withoutVisibleTest = analyzer.metrics(starter);
        Optional<RefactoringMetrics> withVisibleTest = analyzer.metrics(List.of(
                starter.get(0),
                new WorkspaceFile("src/test/java/ar/edu/utn/visible/MainTest.java", "class MainTest {}")));

        assertThat(withVisibleTest).isEqualTo(withoutVisibleTest);
    }

    @Test
    void theSelectedStyleChecksChangeTheStyleScore() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                "class Main { void run() { int unused = 1; } }"));

        RefactoringMetrics defaults = analyzer.metrics(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE,
                StyleCheck.defaults(), files).orElseThrow();
        RefactoringMetrics withUnusedCode = analyzer.metrics(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE,
                Set.of(StyleCheck.UNUSED_CODE), files).orElseThrow();

        assertThat(withUnusedCode.styleScore()).isLessThan(defaults.styleScore());
    }

    @Test
    void doesNotComputeMetricsWithoutJavaSources() {
        assertThat(analyzer.metrics(List.of(new WorkspaceFile("README.md", "# Statement")))).isEmpty();
    }

    @Test
    void doesNotComputeMetricsWhenAJavaSourceCannotBeParsed() {
        assertThat(analyzer.metrics(List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class {")))).isEmpty();
    }

    @Test
    void readsAValidPolicyFromTheHiddenBranch() {
        String manifest = """
                schema_version: 1
                type: REFACTORING
                behavior:
                  require_all_regression_tests_pass: true
                maintainability:
                  require_improvement: true
                  complexity:
                    min_improvement_pct: 10
                  style:
                    max_regression_pct: 0
                """;

        Optional<RefactoringPolicy> policy = analyzer.policy(List.of(
                new WorkspaceFile("tests/refactoring.yml", manifest)));

        assertThat(policy).isPresent();
        assertThat(policy.get().minComplexityImprovementPct()).isEqualByComparingTo("10");
        assertThat(analyzer.policyManifest(List.of(new WorkspaceFile("tests/refactoring.yml", manifest))))
                .contains(manifest);
        assertThat(analyzer.policyManifest(List.of(new WorkspaceFile("template/tests/refactoring.yml", manifest))))
                .contains(manifest);
    }

    @Test
    void ignoresAnInvalidPolicy() {
        assertThat(analyzer.policy(List.of(new WorkspaceFile("tests/refactoring.yml", "type: BUG_FIXING"))))
                .isEmpty();
    }
}
