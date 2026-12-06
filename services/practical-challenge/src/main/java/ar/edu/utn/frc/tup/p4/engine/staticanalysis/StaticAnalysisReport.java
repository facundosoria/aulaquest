package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of parsing a solution's source with a {@link StaticAnalyzer}:
 * one score per static dimension, plus the human-readable findings that
 * explain them for
 * {@link ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator}.
 */
@Value
@Builder
public class StaticAnalysisReport {

    /**
     * Complexity score, 0-100 (higher is simpler).
     */
    private final BigDecimal complexityScore;

    /**
     * Style score, 0-100 (higher is cleaner).
     */
    private final BigDecimal styleScore;

    /**
     * Findings that explain the complexity score, most impactful
     * first. Never mentions test content: it only describes the
     * source's own structure.
     */
    private final List<String> complexityFindings;

    /**
     * Findings that explain the style score, most impactful first.
     * Never mentions test content: it only describes the
     * source's own structure.
     */
    private final List<String> styleFindings;

    /**
     * Approximate cyclomatic complexity of the analyzed methods.
     */
    @Builder.Default
    private final int cyclomaticComplexity = 1;

    /**
     * Maximum nesting depth found in the analyzed methods.
     */
    @Builder.Default
    private final int maxNestingDepth = 0;

    /**
     * Whether at least one source could not be parsed. A parsed subset must
     * never be presented as a complete maintainability score.
     */
    @Builder.Default
    private final boolean parseFailure = false;

    /**
     * Why the report has no scores at all, or {@code null} when it does. A
     * language whose source cannot be analysed (syntax errors, limits, a grammar
     * that cannot load) leaves it set: the static dimensions are then
     * {@link ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState#NOT_APPLICABLE}
     * instead of being scored from an invented value.
     */
    @Builder.Default
    private final String unavailableReason = null;

    /**
     * Structured version of {@link #complexityFindings}: the same findings
     * with their file, method, line and category, in Spanish and addressed
     * to the student. Empty when the report was built without them.
     */
    @Builder.Default
    private final List<FeedbackItem> complexityIssues = List.of();

    /**
     * Structured version of {@link #styleFindings}: the same findings with
     * their file, method, line and category, in Spanish and addressed to
     * the student. Empty when the report was built without them.
     */
    @Builder.Default
    private final List<FeedbackItem> styleIssues = List.of();
}
