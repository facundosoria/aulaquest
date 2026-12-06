package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The static analyzers a refactoring evaluation may use. It is deliberately separate from the global
 * {@link StaticAnalyzerRegistry}: a language may have a refactoring analyzer without changing the static
 * dimensions of its other challenge types.
 */
@SuppressWarnings("PMD.CommentSize")
public final class RefactoringStaticAnalysis {

    /** Analyzers available to refactoring, keyed by language. */
    private final StaticAnalyzerRegistry analyzers;

    /**
     * Creates the capability with its analyzers.
     * @param definitions the refactoring analyzers, one per language
     */
    public RefactoringStaticAnalysis(List<StaticAnalyzer> definitions) {
        this(new StaticAnalyzerRegistry(definitions));
    }

    /**
     * Creates the capability over a prepared registry, for tests and for callers that own one.
     * @param registry the refactoring analyzer registry
     */
    public RefactoringStaticAnalysis(StaticAnalyzerRegistry registry) {
        this.analyzers = registry;
    }

    /**
     * The analyzer of a language.
     * @param language the challenge language
     * @return the analyzer, or empty when refactoring does not support the language
     */
    public Optional<StaticAnalyzer> find(ProgrammingLanguage language) {
        return analyzers.find(language);
    }

    /**
     * Whether refactoring supports a language.
     * @param language the challenge language
     * @return true when an analyzer is available
     */
    public boolean supports(ProgrammingLanguage language) {
        return analyzers.find(language).isPresent();
    }

    /**
     * Analyzes the files with the language analyzer and the given style checks.
     * @param language the challenge language
     * @param files the source files
     * @param styleChecks the style checks to evaluate
     * @return the report, or empty when no analyzer supports the language
     */
    public Optional<StaticAnalysisReport> analyze(ProgrammingLanguage language, List<SourceFile> files,
            Set<StyleCheck> styleChecks) {
        return analyzers.find(language).map(analyzer -> analyzer.analyze(files, styleChecks));
    }

    /**
     * The style checks the language can evaluate.
     * @param language the challenge language
     * @return the catalog, empty when unsupported
     */
    public Set<StyleCheck> styleChecksOf(ProgrammingLanguage language) {
        return analyzers.styleChecksOf(language);
    }

    /**
     * The style checks the language evaluates when the rubric does not choose.
     * @param language the challenge language
     * @return the defaults, empty when unsupported
     */
    public Set<StyleCheck> defaultStyleChecksOf(ProgrammingLanguage language) {
        return analyzers.defaultStyleChecksOf(language);
    }

    /**
     * The dimensions a refactoring rubric of the language may weigh.
     * @param language the challenge language
     * @return the dimensions, correctness alone when unsupported
     */
    public List<String> applicableDimensionsOf(ProgrammingLanguage language) {
        return analyzers.applicableDimensionsOf(language).stream()
                .filter(dimension -> !"performance".equals(dimension))
                .toList();
    }

    /**
     * The registry to pass to an engine evaluation.
     * @return the refactoring analyzer registry
     */
    public StaticAnalyzerRegistry registry() {
        return analyzers;
    }
}
