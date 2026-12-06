package ar.edu.utn.frc.tup.p4.refactoring.web.dto;

import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;

import java.math.BigDecimal;

/**
 * Deterministic maintainability metrics of a source tree.
 * @param complexityScore complexity score, 0-100
 * @param styleScore style score, 0-100
 * @param cyclomaticComplexity approximate cyclomatic complexity
 * @param maxNestingDepth maximum nesting depth
 * @param complexityIssueCount number of complexity findings
 * @param styleIssueCount number of style findings
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
public record RefactoringMetricsResponse(
        @JsonProperty("complexity_score") BigDecimal complexityScore,
        @JsonProperty("style_score") BigDecimal styleScore,
        @JsonProperty("cyclomatic_complexity") int cyclomaticComplexity,
        @JsonProperty("max_nesting_depth") int maxNestingDepth,
        @JsonProperty("complexity_issue_count") int complexityIssueCount,
        @JsonProperty("style_issue_count") int styleIssueCount) {

    /**
     * Builds the response of a metrics snapshot.
     * @param metrics the metrics, may be null
     * @return the response, or null
     */
    public static RefactoringMetricsResponse from(RefactoringMetrics metrics) {
        if (metrics == null) {
            return null;
        }
        return RefactoringMetricsResponse.builder()
                .complexityScore(metrics.complexityScore())
                .styleScore(metrics.styleScore())
                .cyclomaticComplexity(metrics.cyclomaticComplexity())
                .maxNestingDepth(metrics.maxNestingDepth())
                .complexityIssueCount(metrics.complexityIssueCount())
                .styleIssueCount(metrics.styleIssueCount())
                .build();
    }
}
