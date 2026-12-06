package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The registry separates "the language has an analyzer" from "the language has calibrated performance",
 * so C# gets correctness, complexity and style while Java keeps all four and JavaScript keeps its baseline.
 */
class StaticAnalyzerRegistryDimensionsTest {

    private final StaticAnalyzerRegistry registry = new StaticAnalyzerRegistry();

    @Test
    void javaKeepsCorrectnessPerformanceComplexityAndStyle() {
        assertThat(registry.find(ProgrammingLanguage.JAVA).orElseThrow()).isInstanceOf(JavaStaticAnalyzer.class);
        assertThat(registry.applicableDimensionsOf(ProgrammingLanguage.JAVA))
                .containsExactly("correctness", "performance", "complexity", "style");
    }

    @Test
    void csharpGetsCorrectnessComplexityAndStyleButNotPerformance() {
        assertThat(registry.find(ProgrammingLanguage.CSHARP).orElseThrow())
                .isInstanceOf(CSharpStaticAnalyzer.class);
        assertThat(registry.applicableDimensionsOf(ProgrammingLanguage.CSHARP))
                .containsExactly("correctness", "complexity", "style");
        assertThat(registry.applicableDimensionsOf(ProgrammingLanguage.CSHARP)).doesNotContain("performance");
    }

    @Test
    void csharpPublishesTheWholeStyleCatalogAndTheThreeDefaults() {
        assertThat(registry.styleChecksOf(ProgrammingLanguage.CSHARP))
                .containsExactly(StyleCheck.values());
        assertThat(registry.defaultStyleChecksOf(ProgrammingLanguage.CSHARP))
                .containsExactly(StyleCheck.NAMING, StyleCheck.LONG_METHOD, StyleCheck.DUPLICATE_LITERAL);
    }

    @Test
    void javascriptKeepsItsBaseline() {
        assertThat(registry.find(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
        assertThat(registry.applicableDimensionsOf(ProgrammingLanguage.JAVASCRIPT)).containsExactly("correctness");
        assertThat(registry.styleChecksOf(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
        assertThat(registry.defaultStyleChecksOf(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
    }

    @Test
    void onlyTheCalibratedLanguageReportsCalibratedPerformance() {
        assertThat(new JavaStaticAnalyzer().hasCalibratedPerformance()).isTrue();
        assertThat(new CSharpStaticAnalyzer().hasCalibratedPerformance()).isFalse();
        assertThat(new JavaScriptStaticAnalyzer().hasCalibratedPerformance()).isFalse();
    }
}
