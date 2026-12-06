package ar.edu.utn.frc.tup.p4.refactoring.web.dto;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewView;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.workspace.application.PreviewFailureStage;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The preview of an unsaved refactoring draft, as the professor sees it.
 * @param previewId the preview identifier
 * @param status its state
 * @param metrics the draft metrics
 * @param baselineMetrics the frozen baseline metrics
 * @param complexityImprovementPct the draft complexity improvement
 * @param styleRegressionPct the draft style regression
 * @param minComplexityImprovementPct the policy minimum
 * @param maxStyleRegressionPct the policy maximum
 * @param failingTests the ids of the failed tests
 * @param passingTests the ids of the passed tests
 * @param errorCode stable preview failure code, null for legacy or other outcomes
 * @param reason why the preview is not usable
 * @param requestedAt when it was requested
 * @param completedAt when it ended
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
public record RefactoringPreviewResponse(
        @JsonProperty("preview_id") String previewId,
        @JsonProperty("status")
        @Schema(allowableValues = {"PENDING", "READY", "INVALID", "FAILED"}) String status,
        @JsonProperty("metrics") RefactoringMetricsResponse metrics,
        @JsonProperty("baseline_metrics") RefactoringMetricsResponse baselineMetrics,
        @JsonProperty("complexity_improvement_pct") BigDecimal complexityImprovementPct,
        @JsonProperty("style_regression_pct") BigDecimal styleRegressionPct,
        @JsonProperty("min_complexity_improvement_pct") BigDecimal minComplexityImprovementPct,
        @JsonProperty("max_style_regression_pct") BigDecimal maxStyleRegressionPct,
        @JsonProperty("failing_tests") List<String> failingTests,
        @JsonProperty("passing_tests") List<String> passingTests,
        @JsonProperty("reason") String reason,
        @JsonProperty("error_code") String errorCode,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("completed_at") Instant completedAt) {

    /**
     * Builds the response of a preview.
     * @param view the preview
     * @return the response
     */
    public static RefactoringPreviewResponse from(RefactoringPreviewView view) {
        PracticalErrorCode errorCode = view.getStatus() == BaselineStatus.FAILED
                ? failureCode(view.getReason()) : null;
        return RefactoringPreviewResponse.builder()
                .previewId(view.getPreviewId())
                .status(view.getStatus().name())
                .metrics(RefactoringMetricsResponse.from(view.getMetrics()))
                .baselineMetrics(RefactoringMetricsResponse.from(view.getBaselineMetrics()))
                .complexityImprovementPct(view.getComplexityImprovementPct())
                .styleRegressionPct(view.getStyleRegressionPct())
                .minComplexityImprovementPct(view.getMinComplexityImprovementPct())
                .maxStyleRegressionPct(view.getMaxStyleRegressionPct())
                .failingTests(view.getFailingTests())
                .passingTests(view.getPassingTests())
                .reason(view.getReason())
                .errorCode(errorCode == null ? null : errorCode.code())
                .requestedAt(view.getRequestedAt())
                .completedAt(view.getCompletedAt())
                .build();
    }

    private static PracticalErrorCode failureCode(String reason) {
        PracticalErrorCode stageCode = PreviewFailureStage.codeOf(reason);
        if (stageCode == null && reason != null && reason.startsWith(BaselineOutcome.COMPILATION_PREFIX)) {
            return PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_COMPILATION_FAILED;
        }
        return stageCode;
    }
}
