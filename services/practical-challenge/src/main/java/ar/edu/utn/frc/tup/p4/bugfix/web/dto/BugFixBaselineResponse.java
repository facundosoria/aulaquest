package ar.edu.utn.frc.tup.p4.bugfix.web.dto;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineView;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewErrors;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * The run of the hidden tests against the original code of a bug-fixing
 * challenge, as the professor sees it.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class BugFixBaselineResponse {

    /** The run. */
    @JsonProperty("baseline_id")
    private String baselineId;

    /** Its state. */
    @JsonProperty("status")
    @Schema(allowableValues = {"PENDING", "READY", "INVALID", "FAILED"})
    private String status;

    /** The template commit that was run. */
    @JsonProperty("template_commit_sha")
    private String templateCommitSha;

    /** The tests commit that was run, null when the challenge has no tests. */
    @JsonProperty("tests_commit_sha")
    private String testsCommitSha;

    /** Tests that failed with the original code: the ones the student fixes. */
    @JsonProperty("failing_tests")
    private List<String> failingTests;

    /** Tests that already passed with the original code. */
    @JsonProperty("passing_tests")
    private List<String> passingTests;

    /** Why the run is not usable, null when it is. */
    @JsonProperty("reason")
    private String reason;

    /** Stable classification used for localized authoring feedback. */
    @JsonProperty("error_code")
    private String errorCode;

    /** When it was requested. */
    @JsonProperty("requested_at")
    private Instant requestedAt;

    /** When it ended, null while pending. */
    @JsonProperty("completed_at")
    private Instant completedAt;

    /**
     * Builds the response of a run.
     * @param view the run
     * @return the response
     */
    public static BugFixBaselineResponse from(BugFixBaselineView view) {
        var code = BugFixPreviewErrors.code(BugFixPreviewStatus.valueOf(view.getStatus().name()), view.getReason());
        return BugFixBaselineResponse.builder()
                .baselineId(view.getBaselineId())
                .status(view.getStatus().name())
                .templateCommitSha(view.getTemplateCommitSha())
                .testsCommitSha(view.getTestsCommitSha())
                .failingTests(view.getFailingTests())
                .passingTests(view.getPassingTests())
                .reason(view.getReason())
                .errorCode(code == null ? null : code.code())
                .requestedAt(view.getRequestedAt())
                .completedAt(view.getCompletedAt())
                .build();
    }
}
