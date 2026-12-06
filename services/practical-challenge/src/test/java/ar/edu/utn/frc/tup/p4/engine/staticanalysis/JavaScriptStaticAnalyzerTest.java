package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JavaScriptStaticAnalyzerTest {

    private final JavaScriptStaticAnalyzer analyzer = new JavaScriptStaticAnalyzer();

    @Test
    void computesComplexityAndStyleFindings() {
        StaticAnalysisReport report = analyzer.analyze(List.of(file("src/app.js", """
                class inventory {
                  add(product) {
                    const label = "same-value";
                    if (!product) { return label; }
                    if (product.a) {
                      if (product.b) {
                        if (product.c) { return "same-value"; }
                      }
                    }
                    return label;
                  }
                }
                """)));

        assertThat(report.isParseFailure()).isFalse();
        assertThat(report.getComplexityScore()).isNotNull();
        assertThat(report.getStyleScore()).isNotNull();
        assertThat(report.getComplexityIssues()).isNotEmpty();
        assertThat(report.getStyleIssues()).isNotEmpty();
        assertThat(report.getStyleIssues()).anyMatch(issue -> "NAMING".equals(issue.category()));
        assertThat(report.getStyleIssues()).anyMatch(issue -> "DUPLICATE_LITERAL".equals(issue.category()));
    }

    @Test
    void aSyntaxErrorProducesAParseFailureWithoutScores() {
        StaticAnalysisReport report = analyzer.analyze(List.of(file("src/broken.js", "class {")));

        assertThat(report.isParseFailure()).isTrue();
        assertThat(report.getComplexityScore()).isNull();
        assertThat(report.getStyleScore()).isNull();
    }

    @Test
    void theAnalyzerHonorsTheSelectedStyleChecks() {
        List<SourceFile> files = List.of(file("src/app.js", "const unusedValue = 1;\n"));

        StaticAnalysisReport defaults = analyzer.analyze(files, StyleCheck.defaults());
        StaticAnalysisReport withUnused = analyzer.analyze(files, Set.of(StyleCheck.UNUSED_CODE));

        assertThat(withUnused.getStyleScore()).isLessThan(defaults.getStyleScore());
    }

    @Test
    void tooManyFilesProduceAParseFailure() {
        List<SourceFile> files = new ArrayList<>();
        for (int index = 0; index <= 300; index++) {
            files.add(file("src/f" + index + ".js", "let value = 1;\n"));
        }

        StaticAnalysisReport report = analyzer.analyze(files);

        assertThat(report.isParseFailure()).isTrue();
    }

    @Test
    void theAnalyzerIsNotInTheGlobalRegistry() {
        assertThat(new StaticAnalyzerRegistry().find(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT))
                .isEmpty();
        assertThat(new RefactoringStaticAnalysis(List.of(analyzer))
                .find(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT)).isPresent();
        assertThat(new RefactoringStaticAnalysis(List.of(analyzer))
                .applicableDimensionsOf(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT))
                .containsExactly("correctness", "complexity", "style");
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
