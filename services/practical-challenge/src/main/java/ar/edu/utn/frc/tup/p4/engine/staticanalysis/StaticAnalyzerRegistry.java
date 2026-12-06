package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Looks up the {@link StaticAnalyzer} registered for a language. A
 * language with no analyzer registered is a normal, expected case: it
 * means the static dimensions are
 * {@link ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState#NOT_APPLICABLE}
 * for that language, not an error.
 */
public final class StaticAnalyzerRegistry {

    /**
     * Registered analyzers, keyed by the language they support.
     */
    private final Map<ProgrammingLanguage, StaticAnalyzer> analyzersByLanguage;

    /**
     * Creates the registry with the engine's built-in analyzers. Java keeps the
     * performance dimension because its times are calibrated; C# has an analyzer
     * for complexity and style but no calibrated performance.
     */
    public StaticAnalyzerRegistry() {
        this(List.of(new JavaStaticAnalyzer(), new CSharpStaticAnalyzer()));
    }

    /**
     * Creates the registry with a custom set of analyzers. Used by
     * tests to simulate a language with no analyzer registered by
     * passing an empty list.
     * @param analyzers the analyzers to register, one per language
     */
    public StaticAnalyzerRegistry(List<StaticAnalyzer> analyzers) {
        this.analyzersByLanguage = analyzers.stream()
                .collect(Collectors.toUnmodifiableMap(StaticAnalyzer::language, Function.identity()));
    }

    /**
     * Finds the analyzer registered for a language.
     * @param language the language of the solution
     * @return the analyzer, or empty if none is registered for it
     */
    public Optional<StaticAnalyzer> find(ProgrammingLanguage language) {
        return Optional.ofNullable(analyzersByLanguage.get(language));
    }

    /**
     * The style criteria a rubric of a language may select, in catalog order.
     * A language with no analyzer has none: its style dimension is not
     * applicable.
     * @param language the language of the rubric
     * @return the criteria of the language
     */
    public Set<StyleCheck> styleChecksOf(ProgrammingLanguage language) {
        return find(language).map(StaticAnalyzer::styleCatalog).orElse(Set.of());
    }

    /**
     * The criteria a rubric of a language evaluates when it does not choose.
     * @param language the language of the rubric
     * @return the default criteria, none when the language has no analyzer
     */
    public Set<StyleCheck> defaultStyleChecksOf(ProgrammingLanguage language) {
        return find(language).map(StaticAnalyzer::defaultStyleChecks).orElse(Set.of());
    }

    /**
     * Dimensions a rubric of a language can weigh. Complexity and style need its
     * analyzer; performance needs calibrated times, which only some languages
     * have. A language without analyzer weighs correctness alone.
     * @param language the language of the rubric
     * @return the weight keys, in rubric order
     */
    public List<String> applicableDimensionsOf(ProgrammingLanguage language) {
        return find(language)
                .map(analyzer -> dimensionsOf(analyzer.hasCalibratedPerformance()))
                .orElseGet(() -> List.of("correctness"));
    }

    private static List<String> dimensionsOf(boolean calibratedPerformance) {
        List<String> dimensions = new java.util.ArrayList<>(List.of("correctness"));
        if (calibratedPerformance) {
            dimensions.add("performance");
        }
        dimensions.add("complexity");
        dimensions.add("style");
        return List.copyOf(dimensions);
    }
}
