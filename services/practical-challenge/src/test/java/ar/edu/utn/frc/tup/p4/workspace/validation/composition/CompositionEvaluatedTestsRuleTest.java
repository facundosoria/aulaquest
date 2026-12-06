package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * CMP-009 reports, with the severity of the not scored case, a selected
 * component whose only suite selects its unchanged starter hidden test.
 */
class CompositionEvaluatedTestsRuleTest {

    private static final String COMPONENT = "{\"id\":\"%s\",\"technology_id\":\"javascript\","
            + "\"runtime_ref\":\"javascript\",\"function\":\"BACKEND\",\"mode\":\"CONSOLE\","
            + "\"root\":\"components/%s\",\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},"
            + "{\"id\":\"test\",\"kind\":\"TEST\"}],\"depends_on\":[],\"tests\":[]}";

    private static final String STARTER = "tests/components/js-console/hidden/js-console-starter.test.js";

    private static final String STARTER_SOURCE = String.join("\n",
            "import { describe, expect, it } from 'vitest';", "",
            "describe('js-console starter contract', () => {", "",
            "  it('runs the project tests', () => {", "    expect(true).toBe(true);", "  });", "});", "");

    private static final String GRADING = "schemaVersion: 1\nprofile: node22-vitest\nsuites:\n"
            + "  - id: js-console-starter\n    points: 1\n    select:\n"
            + "      classes: [\"hidden/js-console-starter.test.js\"]\n"
            + "suite_to_component:\n  js-console-starter: js-console\n";

    @Test
    void anUnchangedStarterAloneIsAWarningOfTheSameRule() {
        List<TemplateDiagnostic> found = evaluate(STARTER_SOURCE);

        assertThat(found).singleElement().satisfies(finding -> {
            assertThat(finding.code()).isEqualTo("CMP-009");
            assertThat(finding.severity()).isEqualTo(DiagnosticSeverity.WARN);
            assertThat(finding.params()).containsEntry("component_id", "js-console")
                    .containsEntry("composition_code", "COMPONENT_STARTER_ONLY");
        });
    }

    @Test
    void anEditedStarterIsNotReported() {
        assertThat(evaluate(STARTER_SOURCE.replace("expect(true)", "expect(sum(1, 2))"))).isEmpty();
    }

    private static List<TemplateDiagnostic> evaluate(String starter) {
        CompositionDocument document = CompositionParser.parsePublic(("{\"composition_version\":2,"
                + "\"catalog_version\":1,\"components\":[" + COMPONENT.formatted("js-console", "js-console") + "]}")
                .getBytes(StandardCharsets.UTF_8)).document();
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(("{\"composition_version\":2,"
                + "\"selected_components\":[\"js-console\"],\"components\":[{\"component_id\":\"js-console\","
                + "\"source_root\":\"components/js-console\",\"hidden_tests\":[{\"id\":\"starter\",\"task\":\"test\","
                + "\"path\":\"" + STARTER + "\"}]}]}").getBytes(StandardCharsets.UTF_8)).document();
        CompositionAnalysis analysis = new CompositionAnalysis(true, "PRESENT", ".tpi/composition.json", document,
                evaluation, null, null, null, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(STARTER));
        Map<String, byte[]> blobs = new HashMap<>();
        blobs.put(ValidationContext.key(TemplateTree.TESTS, "tests/grading.yml"),
                GRADING.getBytes(StandardCharsets.UTF_8));
        blobs.put(ValidationContext.key(TemplateTree.TESTS, STARTER), starter.getBytes(StandardCharsets.UTF_8));
        ValidationContext context = new ValidationContext(null, new TemplateTree(TemplateTree.MAIN, "a".repeat(40),
                List.of()), new TemplateTree(TemplateTree.TESTS, "b".repeat(40), List.of()), null, blobs, List.of());
        CompositionAnalyzer analyzer = mock(CompositionAnalyzer.class);
        when(analyzer.analyze(context)).thenReturn(analysis);
        return new CompositionEvaluatedTestsRule(analyzer,
                new CompositionSeverities(new TemplateValidationProperties()), new GradingSuites())
                .evaluate(context);
    }
}
