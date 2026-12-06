package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * CMP-003: the structural diagnostics of the composition validator, reported one to one and not reinterpreted. It
 * is the only gate for them, so no other rule repeats a finding the composition module already makes. What is
 * found about the private evaluation carries only its code and component, because its message could name hidden
 * tests. The capability findings are CMP-007.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionStructureRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-003";

    /** Reads the composition of the template. */
    private final CompositionAnalyzer analyzer;

    /** Resolves the severity of the rule. */
    private final CompositionSeverities severities;


    @Override
    public String code() {
        return RULE_CODE;
    }

    @Override
    public Stage stage() {
        return Stage.STRUCTURE;
    }

    /**
     * Creates the rule.
     * @param compositionAnalyzer reads the composition of the template
     * @param configured resolves the severity of the rule
     */
    public CompositionStructureRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        DiagnosticSeverity severity = severities.of(RULE_CODE, DiagnosticSeverity.WARN);
        List<TemplateDiagnostic> found = new ArrayList<>();
        for (CompositionDiagnostic problem : analysis.structure()) {
            found.add(CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                    analysis.manifestPath(), "The composition manifest breaks a structural rule of the composition",
                    "Repair it with the validation of the editor (POST composition/validate-draft).",
                    "composition_code", problem.code(), "component_id", problem.componentId(),
                    "detail", problem.message()));
        }
        for (CompositionDiagnostic problem : analysis.evaluationStructure()) {
            found.add(CompositionFindings.onTests(severity, RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                    EvaluationDocument.PATH,
                    "The private evaluation is inconsistent with the composition, or the composition cannot be published",
                    "Repair it with the validation of the editor (POST composition/validate-draft).",
                    "composition_code", problem.code(), "component_id", problem.componentId()));
        }
        return found;
    }
}
