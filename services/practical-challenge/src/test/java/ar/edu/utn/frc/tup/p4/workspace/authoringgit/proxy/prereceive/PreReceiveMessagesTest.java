package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveMessages.Style;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** The text the teacher reads: bounded, one line per finding, built only from what a report holds. */
class PreReceiveMessagesTest {

    @Test
    void aFindingIsOneLineWithCodeBranchPathMessageAndHint() {
        List<String> lines = PreReceiveMessages.of(report(List.of(TemplateDiagnostic.error("INV-005",
                DiagnosticCategory.INVALID_CONTENT, "main", "node_modules/", "A dependency folder is versioned",
                "Remove it and add it to .gitignore."))), Style.REFUSED);

        assertThat(lines).containsExactly("Template validation failed (1 error, 0 warnings)",
                "  INV-005 main node_modules/: A dependency folder is versioned -> Remove it and add it to .gitignore.",
                "Fix and push again. Nothing was uploaded to the repository.");
    }

    @Test
    void aFindingWithoutBranchOrPathUsesADash() {
        List<String> lines = PreReceiveMessages.of(report(List.of(TemplateDiagnostic.error("SUP-001",
                DiagnosticCategory.UNSUPPORTED, null, null, "The language has no enabled toolchain", null))),
                Style.REFUSED);

        assertThat(lines.get(1)).isEqualTo("  SUP-001 -: The language has no enabled toolchain");
    }

    @Test
    void neverMoreThanThirtyLinesAndTheRestIsCounted() {
        List<TemplateDiagnostic> many = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            many.add(TemplateDiagnostic.error("INV-003", DiagnosticCategory.UNSUPPORTED, "main", "link" + index, "m",
                    "h"));
        }

        List<String> lines = PreReceiveMessages.of(report(many), Style.REFUSED);

        assertThat(lines).hasSize(PreReceiveMessages.MAX_LINES);
        assertThat(lines.get(0)).isEqualTo("Template validation failed (100 errors, 0 warnings)");
        assertThat(lines.get(lines.size() - 2)).isEqualTo("  +73 more");
        assertThat(lines.get(lines.size() - 1)).startsWith("Fix and push again");
    }

    @Test
    void aPathCannotInjectLinesOrControlCharactersAndIsBounded() {
        String hostile = "a\nremote: forged line\r\u0000" + "x".repeat(500);

        List<String> lines = PreReceiveMessages.of(report(List.of(TemplateDiagnostic.error("INV-001",
                DiagnosticCategory.INVALID_CONTENT, "main", hostile, "m", "h"))), Style.REFUSED);

        assertThat(lines).allSatisfy(line -> assertThat(line).doesNotContain("\n").doesNotContain("\r")
                .doesNotContain("\u0000"));
        assertThat(lines.get(1)).contains("a?remote: forged line??").hasSizeLessThan(300);
    }

    @Test
    void infoFindingsAreNotShownAndNothingIsSaidWhenThereIsNothingToShow() {
        assertThat(PreReceiveMessages.of(report(List.of(TemplateDiagnostic.info("INV-007",
                DiagnosticCategory.INVALID_CONTENT, "main", "a.png", "binary"))), Style.NOTICE)).isEmpty();
        assertThat(PreReceiveMessages.of(report(List.of()), Style.SHADOW)).isEmpty();
    }

    @Test
    void theHeaderSaysWhetherTheModeEnforcesIt() {
        TemplateValidationReport warned = report(List.of(TemplateDiagnostic.warn("SUP-006",
                DiagnosticCategory.INCOMPLETE_CONFIGURATION, null, null, "No test", "Add tests")));

        assertThat(PreReceiveMessages.of(warned, Style.NOTICE).get(0)).isEqualTo(
                "Template validation: 0 errors, 1 warning");
        assertThat(PreReceiveMessages.of(warned, Style.SHADOW).get(0)).isEqualTo(
                "Template validation (shadow, not enforced): 0 errors, 1 warning");
    }

    @Test
    void aRefusalWithoutAReportAndAnUnavailableValidatorHaveTheirOwnWording() {
        assertThat(PreReceiveMessages.refusal("the pack is too large")).containsExactly(
                "Template validation failed (1 error)", "  the pack is too large",
                "Fix and push again. Nothing was uploaded to the repository.");
        assertThat(PreReceiveMessages.unavailable("a rule could not run")).containsExactly(
                "Template validation unavailable: a rule could not run",
                "Nothing was uploaded to the repository. Retry in a few seconds.");
    }

    private static TemplateValidationReport report(List<TemplateDiagnostic> diagnostics) {
        return TemplateValidationReport.assemble("2", "a".repeat(40), null,
                new TemplateValidationReport.Inventory(1, 1, 0), diagnostics, List.of(),
                Instant.parse("2026-10-30T12:00:00Z"));
    }
}
