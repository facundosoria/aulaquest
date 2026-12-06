package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.CompositionSummary;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DetectedProject;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationStatus;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * The static validation report of a template version, as the professor reads it. Every key is snake_case and no
 * member carries file content.
 *
 * @param status outcome of the validation
 * @param validatorVersion version of the rule set that produced it
 * @param mainSha the validated main commit
 * @param testsSha the validated tests commit, absent when the branch does not exist
 * @param fileCount files in the inventory of both branches
 * @param totalBytes bytes in the inventory of both branches
 * @param binaryCount files recognized as binary or not UTF-8
 * @param errorCount findings with severity ERROR
 * @param warningCount findings with severity WARN
 * @param diagnostics the findings
 * @param detectedProjects the projects the descriptors reveal
 * @param validatedAt when the validation ran
 * @param composition the composition block, absent in a report that predates compositions
 * @param hasNewerCommits whether the template advanced since the validated commits
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record TemplateValidationResponse(
        @JsonProperty("status") ValidationStatus status,
        @JsonProperty("validator_version") String validatorVersion,
        @JsonProperty("main_sha") String mainSha,
        @JsonProperty("tests_sha") String testsSha,
        @JsonProperty("file_count") int fileCount,
        @JsonProperty("total_bytes") long totalBytes,
        @JsonProperty("binary_count") int binaryCount,
        @JsonProperty("error_count") int errorCount,
        @JsonProperty("warning_count") int warningCount,
        @JsonProperty("diagnostics") List<TemplateDiagnostic> diagnostics,
        @JsonProperty("detected_projects") List<DetectedProject> detectedProjects,
        @JsonProperty("validated_at") Instant validatedAt,
        @JsonProperty("composition") CompositionSummary composition,
        @JsonProperty("has_newer_commits") boolean hasNewerCommits) {

    /**
     * Builds the response from a stored report.
     * @param report the report
     * @param hasNewerCommits whether the template advanced since the report's commits
     * @return the response
     */
    public static TemplateValidationResponse of(TemplateValidationReport report, boolean hasNewerCommits) {
        return new TemplateValidationResponse(report.status(), report.validatorVersion(), report.mainSha(),
                report.testsSha(), report.fileCount(), report.totalBytes(), report.binaryCount(),
                report.errorCount(), report.warningCount(), report.diagnostics(), report.detectedProjects(),
                report.validatedAt(), report.composition(), hasNewerCommits);
    }
}
