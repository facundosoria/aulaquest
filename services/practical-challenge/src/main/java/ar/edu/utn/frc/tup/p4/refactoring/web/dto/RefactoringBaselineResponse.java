package ar.edu.utn.frc.tup.p4.refactoring.web.dto;

import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineView;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineReasonCategory;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.Instant;
import java.util.List;

/**
 * The baseline run of a refactoring challenge, as the professor sees it.
 * @param baselineId the run identifier
 * @param status its state
 * @param templateCommitSha the starter commit
 * @param testsCommitSha the hidden tests commit
 * @param language the language of the starter
 * @param sourceHash the identity hash of the starter
 * @param failingTests the ids of the failed tests
 * @param passingTests the ids of the passed tests
 * @param metrics the computed metrics
 * @param reason why the run is not usable
 * @param reasonCategory stable category of a terminal reason
 * @param requestedAt when it was requested
 * @param completedAt when it ended
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
public record RefactoringBaselineResponse(
        @JsonProperty("baseline_id") String baselineId,
        @JsonProperty("status")
        @Schema(allowableValues = {"PENDING", "READY", "INVALID", "FAILED"}) String status,
        @JsonProperty("template_commit_sha") String templateCommitSha,
        @JsonProperty("tests_commit_sha") String testsCommitSha,
        @JsonProperty("language") String language,
        @JsonProperty("source_hash") String sourceHash,
        @JsonProperty("failing_tests") List<String> failingTests,
        @JsonProperty("passing_tests") List<String> passingTests,
        @JsonProperty("metrics") RefactoringMetricsResponse metrics,
        @JsonProperty("reason") String reason,
        @JsonProperty("reason_category")
        @Schema(allowableValues = {"OMITTED_TESTS", "TESTS_FAILED", "COMPILATION_FAILED", "TIMEOUT",
                "SANDBOX_FAILURE", "METRICS_UNAVAILABLE", "MISSING_TESTS", "INVALID_POLICY", "INVALID_TEMPLATE",
                "OTHER"}) BaselineReasonCategory reasonCategory,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("completed_at") Instant completedAt) {

    /**
     * Builds the response of a baseline run.
     * @param view the run
     * @return the response
     */
    public static RefactoringBaselineResponse from(RefactoringBaselineView view) {
        return RefactoringBaselineResponse.builder()
                .baselineId(view.getBaselineId())
                .status(view.getStatus().name())
                .templateCommitSha(view.getTemplateCommitSha())
                .testsCommitSha(view.getTestsCommitSha())
                .language(view.getLanguage())
                .sourceHash(view.getSourceHash())
                .failingTests(view.getFailingTests())
                .passingTests(view.getPassingTests())
                .metrics(RefactoringMetricsResponse.from(view.getMetrics()))
                .reason(view.getReason())
                .reasonCategory(view.getReasonCategory())
                .requestedAt(view.getRequestedAt())
                .completedAt(view.getCompletedAt())
                .build();
    }
}
