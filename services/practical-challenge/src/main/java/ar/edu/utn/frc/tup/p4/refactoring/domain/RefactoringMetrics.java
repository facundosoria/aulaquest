package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Deterministic maintainability metrics of a Java source tree. Time, memory
 * and hardware-dependent values are deliberately absent.
 *
 * @param complexityScore complexity score, 0-100, higher is simpler
 * @param styleScore style score, 0-100, higher is cleaner
 * @param cyclomaticComplexity approximate cyclomatic complexity
 * @param maxNestingDepth maximum nesting depth
 * @param complexityIssueCount number of complexity findings
 * @param styleIssueCount number of style findings
 */
@SuppressWarnings("PMD.CommentSize")
public record RefactoringMetrics(BigDecimal complexityScore, BigDecimal styleScore, int cyclomaticComplexity,
        int maxNestingDepth, int complexityIssueCount, int styleIssueCount) {

    /**
     * Reads the metrics of a static analysis report.
     * @param report the report
     * @return the metrics, or empty when the report has no scores
     */
    public static Optional<RefactoringMetrics> from(StaticAnalysisReport report) {
        if (report == null || report.isParseFailure()
                || report.getComplexityScore() == null || report.getStyleScore() == null) {
            return Optional.empty();
        }
        List<String> complexity = report.getComplexityFindings() == null ? List.of() : report.getComplexityFindings();
        List<String> style = report.getStyleFindings() == null ? List.of() : report.getStyleFindings();
        return Optional.of(new RefactoringMetrics(report.getComplexityScore(), report.getStyleScore(),
                report.getCyclomaticComplexity(), report.getMaxNestingDepth(), complexity.size(), style.size()));
    }
}
