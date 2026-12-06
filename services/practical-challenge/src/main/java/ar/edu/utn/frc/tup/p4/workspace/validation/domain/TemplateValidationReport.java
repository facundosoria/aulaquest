package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * Result of the static validation of the exact commits of one template version. It is private to the professor who
 * owns the challenge and never includes file content.
 *
 * @param status outcome of the validation
 * @param validatorVersion version of the rule set that produced it
 * @param mainSha the validated main commit
 * @param testsSha the validated tests commit, null when the branch does not exist
 * @param fileCount files in the inventory of both branches
 * @param totalBytes bytes in the inventory of both branches
 * @param binaryCount files recognized as binary or not UTF-8
 * @param errorCount findings with severity ERROR
 * @param warningCount findings with severity WARN
 * @param diagnostics the findings
 * @param detectedProjects the projects the descriptors reveal
 * @param validatedAt when the validation ran
 * @param composition what the composition manifest declares against what the repository holds; null when the
 *        rule set that produced the report predates compositions
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record TemplateValidationReport(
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
        @JsonProperty("composition") CompositionSummary composition) {

    /**
     * Builds a report without a composition block.
     * @param outcome outcome of the validation
     * @param version version of the rule set
     * @param main the validated main commit
     * @param tests the validated tests commit
     * @param files files in the inventory
     * @param bytes bytes in the inventory
     * @param binaries binary files
     * @param errors findings with severity ERROR
     * @param warnings findings with severity WARN
     * @param findings the findings
     * @param projects the detected projects
     * @param at when the validation ran
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public TemplateValidationReport(ValidationStatus outcome, String version, String main, String tests, int files,
            long bytes, int binaries, int errors, int warnings, List<TemplateDiagnostic> findings,
            List<DetectedProject> projects, Instant at) {
        this(outcome, version, main, tests, files, bytes, binaries, errors, warnings, findings, projects, at, null);
    }

    /**
     * Assembles a report from the findings, deriving the outcome and the counts.
     * @param validatorVersion version of the rule set
     * @param mainSha the validated main commit
     * @param testsSha the validated tests commit
     * @param inventory files, bytes and binaries seen
     * @param diagnostics the findings
     * @param projects the detected projects
     * @param now when the validation ran
     * @return the report
     */
    public static TemplateValidationReport assemble(String validatorVersion, String mainSha, String testsSha,
            Inventory inventory, List<TemplateDiagnostic> diagnostics, List<DetectedProject> projects, Instant now) {
        int errors = count(diagnostics, DiagnosticSeverity.ERROR);
        int warnings = count(diagnostics, DiagnosticSeverity.WARN);
        return new TemplateValidationReport(statusOf(diagnostics, warnings), validatorVersion, mainSha, testsSha,
                inventory.files(), inventory.bytes(), inventory.binaries(), errors, warnings,
                List.copyOf(diagnostics), List.copyOf(projects), now);
    }

    /**
     * Builds the report of a validation that could not read what it needed.
     * @param validatorVersion version of the rule set
     * @param mainSha the main commit
     * @param testsSha the tests commit
     * @param diagnostic the infrastructure finding
     * @param now when it happened
     * @return a report in {@link ValidationStatus#ERROR}
     */
    public static TemplateValidationReport failed(String validatorVersion, String mainSha, String testsSha,
            TemplateDiagnostic diagnostic, Instant now) {
        return assemble(validatorVersion, mainSha, testsSha, new Inventory(0, 0, 0), List.of(diagnostic), List.of(),
                now);
    }

    /**
     * Replaces the findings it shows without touching the outcome or the counts, which were derived from all of them.
     * @param shown the findings the report lists
     * @return the same report listing only those findings
     */
    public TemplateValidationReport withDiagnostics(List<TemplateDiagnostic> shown) {
        return new TemplateValidationReport(status, validatorVersion, mainSha, testsSha, fileCount, totalBytes,
                binaryCount, errorCount, warningCount, List.copyOf(shown), detectedProjects, validatedAt, composition);
    }

    /**
     * Returns the same report with the composition block.
     * @param summary the composition block
     * @return the report carrying it
     */
    public TemplateValidationReport withComposition(CompositionSummary summary) {
        return new TemplateValidationReport(status, validatorVersion, mainSha, testsSha, fileCount, totalBytes,
                binaryCount, errorCount, warningCount, diagnostics, detectedProjects, validatedAt, summary);
    }

    private static int count(List<TemplateDiagnostic> diagnostics, DiagnosticSeverity severity) {
        return (int) diagnostics.stream().filter(diagnostic -> diagnostic.severity() == severity).count();
    }

    private static ValidationStatus statusOf(List<TemplateDiagnostic> diagnostics, int warnings) {
        if (blocking(diagnostics, DiagnosticCategory.INFRASTRUCTURE)) {
            return ValidationStatus.ERROR;
        }
        if (blocking(diagnostics, DiagnosticCategory.INVALID_CONTENT)
                || blocking(diagnostics, DiagnosticCategory.INCOMPLETE_CONFIGURATION)) {
            return ValidationStatus.INVALID;
        }
        if (blocking(diagnostics, DiagnosticCategory.UNSUPPORTED)) {
            return ValidationStatus.UNSUPPORTED;
        }
        return warnings > 0 ? ValidationStatus.VALID_WITH_WARNINGS : ValidationStatus.VALID;
    }

    private static boolean blocking(List<TemplateDiagnostic> diagnostics, DiagnosticCategory category) {
        return diagnostics.stream().anyMatch(diagnostic -> diagnostic.severity() == DiagnosticSeverity.ERROR
                && diagnostic.category() == category);
    }

    /**
     * Totals of the inventory.
     * @param files number of files
     * @param bytes sum of their sizes
     * @param binaries number of binary files
     */
    public record Inventory(int files, long bytes, int binaries) {
    }
}
