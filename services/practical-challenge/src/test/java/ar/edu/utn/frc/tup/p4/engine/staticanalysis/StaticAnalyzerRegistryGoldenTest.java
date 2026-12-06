package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.EngineConfiguration;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the Phase 0 baseline of the deterministic C# rubric plan: which analyzers the engine wires,
 * the dimensions each language may weigh and the style catalog each one publishes. Phase B adds a
 * C# analyzer, so every value asserted here for Java and JavaScript must stay identical.
 *
 * <p>The registry is taken from {@link EngineConfiguration}, not built by hand, so the test covers
 * the production wiring as well.
 */
class StaticAnalyzerRegistryGoldenTest {

    /** Dimensions of the only language with a registered analyzer, in rubric order. */
    private static final List<String> JAVA_DIMENSIONS =
            List.of("correctness", "performance", "complexity", "style");

    /** Dimensions of a language with no registered analyzer. */
    private static final List<String> CORRECTNESS_ONLY = List.of("correctness");

    /** Dimensions of C# once Phase B registers its analyzer: performance stays uncalibrated. */
    private static final List<String> CSHARP_DIMENSIONS = List.of("correctness", "complexity", "style");

    /** Refactoring dimensions of a language with a registered analyzer: performance is left out. */
    private static final List<String> REFACTORING_DIMENSIONS = List.of("correctness", "complexity", "style");

    /** Java style catalog, in enum (catalog) order. */
    private static final List<String> STYLE_CATALOG = List.of("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL",
            "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");

    /** Style criteria a rubric evaluates when it does not choose. */
    private static final List<String> STYLE_DEFAULTS = List.of("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");

    private final EngineConfiguration configuration = new EngineConfiguration();

    @Test
    void theEngineRegistersTheJavaAndCSharpAnalyzers() {
        StaticAnalyzerRegistry registry = configuration.staticAnalyzerRegistry();

        assertThat(registry.find(ProgrammingLanguage.JAVA)).isPresent();
        assertThat(registry.find(ProgrammingLanguage.CSHARP)).isPresent();
        assertThat(registry.find(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
        assertThat(registry.find(ProgrammingLanguage.TYPESCRIPT)).isEmpty();
        assertThat(registry.find(ProgrammingLanguage.SQL)).isEmpty();
    }

    @Test
    void javaWeighsTheFourDimensionsAndPublishesTheWholeStyleCatalog() {
        StaticAnalyzerRegistry registry = configuration.staticAnalyzerRegistry();

        assertThat(registry.applicableDimensionsOf(ProgrammingLanguage.JAVA))
                .containsExactlyElementsOf(JAVA_DIMENSIONS);
        assertThat(names(registry.styleChecksOf(ProgrammingLanguage.JAVA)))
                .containsExactlyElementsOf(STYLE_CATALOG);
        assertThat(names(registry.defaultStyleChecksOf(ProgrammingLanguage.JAVA)))
                .containsExactlyElementsOf(STYLE_DEFAULTS);
    }

    @Test
    void javascriptWeighsCorrectnessAloneInTheGlobalRegistry() {
        StaticAnalyzerRegistry registry = configuration.staticAnalyzerRegistry();

        assertThat(registry.applicableDimensionsOf(ProgrammingLanguage.JAVASCRIPT))
                .containsExactlyElementsOf(CORRECTNESS_ONLY);
        assertThat(registry.styleChecksOf(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
        assertThat(registry.defaultStyleChecksOf(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
    }

    @Test
    void csharpWeighsCorrectnessComplexityAndStyleWithTheSameStyleCatalogAsJava() {
        StaticAnalyzerRegistry registry = configuration.staticAnalyzerRegistry();

        assertThat(registry.applicableDimensionsOf(ProgrammingLanguage.CSHARP))
                .containsExactlyElementsOf(CSHARP_DIMENSIONS);
        assertThat(names(registry.styleChecksOf(ProgrammingLanguage.CSHARP)))
                .containsExactlyElementsOf(STYLE_CATALOG);
        assertThat(names(registry.defaultStyleChecksOf(ProgrammingLanguage.CSHARP)))
                .containsExactlyElementsOf(STYLE_DEFAULTS);
    }

    @Test
    void everyLanguageWithoutAnAnalyzerWeighsCorrectnessAlone() {
        StaticAnalyzerRegistry registry = configuration.staticAnalyzerRegistry();

        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVASCRIPT,
                ProgrammingLanguage.TYPESCRIPT, ProgrammingLanguage.SQL)) {
            assertThat(registry.applicableDimensionsOf(language)).as(language.name())
                    .containsExactlyElementsOf(CORRECTNESS_ONLY);
        }
    }

    @Test
    void theRefactoringCapabilityWiredByTheEngineServesJavaJavaScriptAndCSharpButNotSql() {
        RefactoringStaticAnalysis refactoring = configuration.refactoringStaticAnalysis();

        assertThat(refactoring.supports(ProgrammingLanguage.JAVA)).isTrue();
        assertThat(refactoring.supports(ProgrammingLanguage.JAVASCRIPT)).isTrue();
        assertThat(refactoring.supports(ProgrammingLanguage.CSHARP)).isTrue();
        assertThat(refactoring.supports(ProgrammingLanguage.SQL)).isFalse();
        assertThat(refactoring.applicableDimensionsOf(ProgrammingLanguage.JAVA))
                .containsExactlyElementsOf(REFACTORING_DIMENSIONS);
        assertThat(refactoring.applicableDimensionsOf(ProgrammingLanguage.JAVASCRIPT))
                .containsExactlyElementsOf(REFACTORING_DIMENSIONS);
        assertThat(refactoring.applicableDimensionsOf(ProgrammingLanguage.CSHARP))
                .containsExactlyElementsOf(REFACTORING_DIMENSIONS);
        assertThat(refactoring.applicableDimensionsOf(ProgrammingLanguage.SQL))
                .containsExactlyElementsOf(CORRECTNESS_ONLY);
        assertThat(names(refactoring.styleChecksOf(ProgrammingLanguage.JAVASCRIPT)))
                .containsExactlyElementsOf(STYLE_CATALOG);
        assertThat(names(refactoring.defaultStyleChecksOf(ProgrammingLanguage.JAVASCRIPT)))
                .containsExactlyElementsOf(STYLE_DEFAULTS);
        assertThat(refactoring.styleChecksOf(ProgrammingLanguage.CSHARP)).isEqualTo(StyleCheck.all());
        assertThat(names(refactoring.defaultStyleChecksOf(ProgrammingLanguage.CSHARP)))
                .containsExactlyElementsOf(STYLE_DEFAULTS);
        assertThat(refactoring.styleChecksOf(ProgrammingLanguage.SQL)).isEmpty();
    }

    private static List<String> names(Set<StyleCheck> checks) {
        return Arrays.stream(StyleCheck.values()).filter(checks::contains).map(StyleCheck::name).toList();
    }
}
