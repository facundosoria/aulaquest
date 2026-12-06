package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.CompositionSummary;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DetectedProject;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationStatus;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeContentStatusResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateValidationResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The wire contract of the validation: every key of the report and of the new content-status fields is snake_case,
 * with no camelCase sibling, and a service reading the content status sees no new key while there is no validation.
 */
class TemplateValidationWireContractTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void theResponseUsesSnakeCaseKeysOnlyAtEveryLevel() throws Exception {
        TemplateValidationResponse response = TemplateValidationResponse.of(report(), true);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(response));

        assertThat(json.fieldNames()).toIterable().containsExactlyInAnyOrder("status", "validator_version",
                "main_sha", "tests_sha", "file_count", "total_bytes", "binary_count", "error_count",
                "warning_count", "diagnostics", "detected_projects", "validated_at", "has_newer_commits");
        assertThat(keys(json)).allMatch(key -> key.equals(key.toLowerCase(java.util.Locale.ROOT)));
        assertThat(json.get("diagnostics").get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("code",
                "severity", "category", "branch", "path", "message", "hint", "repairable");
        assertThat(json.get("detected_projects").get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("root",
                "kind", "descriptor", "branch");
    }

    @Test
    void theStoredReportUsesTheSameKeysAndReadsBackIdentically() throws Exception {
        TemplateValidationReport report = report();

        String json = mapper.writeValueAsString(report);

        assertThat(json).contains("\"main_sha\"", "\"validator_version\"").doesNotContain("mainSha");
        assertThat(mapper.readValue(json, TemplateValidationReport.class)).isEqualTo(report);
    }

    @Test
    void anAbsentTestsBranchAndNoPathAreLeftOutInsteadOfNull() throws Exception {
        TemplateValidationReport report = new TemplateValidationReport(ValidationStatus.VALID, "1", "a".repeat(40),
                null, 1, 1, 0, 0, 0, List.of(TemplateDiagnostic.info("INV-007", DiagnosticCategory.INVALID_CONTENT,
                null, null, "x")), List.of(), Instant.parse("2026-10-29T12:00:00Z"));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(report));

        assertThat(json.has("tests_sha")).isFalse();
        assertThat(json.get("diagnostics").get(0).has("path")).isFalse();
    }

    @Test
    void theContentStatusKeepsItsShapeUntilThereIsAValidationToReport() throws Exception {
        JsonNode bare = mapper.readTree(mapper.writeValueAsString(
                new ChallengeContentStatusResponse(true, List.of())));
        JsonNode reported = mapper.readTree(mapper.writeValueAsString(
                new ChallengeContentStatusResponse(false, List.of("x"), "INVALID", 2)));

        assertThat(bare.fieldNames()).toIterable().containsExactlyInAnyOrder("complete", "missing");
        assertThat(reported.fieldNames()).toIterable().containsExactlyInAnyOrder("complete", "missing",
                "validation_status", "validation_errors");
    }

    @Test
    void theCompositionBlockAndTheParamsOfAFindingUseSnakeCaseKeysAndReadBackIdentically() throws Exception {
        TemplateDiagnostic finding = TemplateDiagnostic.warn("CMP-006", DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                "main", "web", "A project of the repository is not covered by any component", "Add a component.")
                .withParams(java.util.Map.of("technology_id", "angular"));
        TemplateValidationReport report = new TemplateValidationReport(ValidationStatus.VALID_WITH_WARNINGS, "2",
                "a".repeat(40), "b".repeat(40), 3, 120, 1, 0, 1, List.of(finding), List.of(),
                Instant.parse("2026-10-30T12:00:00Z")).withComposition(new CompositionSummary("PRESENT", "a".repeat(64),
                "b".repeat(64), "c".repeat(64), 2, List.of(new CompositionSummary.ProjectRef(".", "java")),
                List.of(new CompositionSummary.ProjectRef("web", "angular"))));

        String text = mapper.writeValueAsString(report);
        JsonNode json = mapper.readTree(text);

        assertThat(json.get("composition").fieldNames()).toIterable().containsExactlyInAnyOrder("status",
                "composition_sha256", "composition_canonical_sha256", "evaluation_sha256", "component_count",
                "covered_projects", "uncovered_projects");
        assertThat(json.get("composition").get("covered_projects").get(0).fieldNames()).toIterable()
                .containsExactlyInAnyOrder("root", "technology_id");
        assertThat(json.get("diagnostics").get(0).get("params").fieldNames()).toIterable()
                .containsExactly("technology_id");
        assertThat(keys(json)).allMatch(key -> key.equals(key.toLowerCase(java.util.Locale.ROOT)));
        assertThat(mapper.readValue(text, TemplateValidationReport.class)).isEqualTo(report);
    }

    private static TemplateValidationReport report() {
        return new TemplateValidationReport(ValidationStatus.INVALID, "1", "a".repeat(40), "b".repeat(40), 3, 120, 1,
                1, 0, List.of(TemplateDiagnostic.error("INV-001", DiagnosticCategory.INVALID_CONTENT, "main",
                "src/aux.java", "A name is a reserved device name on Windows", "Rename it.")),
                List.of(new DetectedProject("", "maven", "pom.xml", "main")), Instant.parse("2026-10-29T12:00:00Z"));
    }

    private static List<String> keys(JsonNode node) {
        List<String> found = new ArrayList<>();
        node.fieldNames().forEachRemaining(found::add);
        node.forEach(child -> {
            if (child.isObject()) {
                found.addAll(keys(child));
            } else if (child.isArray()) {
                child.forEach(item -> found.addAll(keys(item)));
            }
        });
        return found;
    }
}
