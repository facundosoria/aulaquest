package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Set;

/**
 * Parses a solution's AST for one specific language, without running
 * it. Looked up by {@link StaticAnalyzerRegistry}; a language without a
 * registered implementation gets
 * {@link ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState#NOT_APPLICABLE}
 * static dimensions instead of an error.
 */
public interface StaticAnalyzer {

    /**
     * The language this analyzer parses.
     * @return the supported language
     */
    ProgrammingLanguage language();

    /**
     * Analyzes every file of the solution together, so metrics such as
     * duplication are computed across files rather than per file.
     * @param files the solution's files, at least one
     * @return the resulting report
     */
    StaticAnalysisReport analyze(List<SourceFile> files);

    /**
     * Analyzes the solution evaluating only the given style criteria. An
     * analyzer with no configurable style ignores them, which is what the
     * default does.
     * @param files the solution's files, at least one
     * @param styleChecks the style criteria that count for this rubric
     * @return the resulting report
     */
    default StaticAnalysisReport analyze(List<SourceFile> files, Set<StyleCheck> styleChecks) {
        return analyze(files);
    }

    /**
     * The style criteria this analyzer can evaluate, in catalog order. A rubric
     * of the language may only select among them.
     * @return the criteria of the language, none for an analyzer without
     *         configurable style
     */
    default Set<StyleCheck> styleCatalog() {
        return Set.of();
    }

    /**
     * The criteria a rubric of the language evaluates when it does not choose.
     * @return the default criteria, a subset of the catalog
     */
    default Set<StyleCheck> defaultStyleChecks() {
        return Set.of();
    }

    /**
     * Whether the per-case times of this language are calibrated, so the
     * performance dimension can be scored. Most languages have an analyzer
     * without calibrated times: their rubric weighs correctness, complexity and
     * style, and performance stays not applicable.
     * @return true only when performance has a calibration to compare against
     */
    default boolean hasCalibratedPerformance() {
        return false;
    }
}
