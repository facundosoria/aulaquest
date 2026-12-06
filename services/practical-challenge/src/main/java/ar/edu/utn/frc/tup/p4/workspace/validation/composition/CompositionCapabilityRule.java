package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * CMP-007: a component asks for a technology, function or mode this deployment cannot run, according to the
 * capability service of the composition module. The attempt of a student could not start that component.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionCapabilityRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-007";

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
    public CompositionCapabilityRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        DiagnosticSeverity severity = severities.of(RULE_CODE, DiagnosticSeverity.ERROR);
        List<TemplateDiagnostic> found = new ArrayList<>();
        for (CompositionDiagnostic problem : analysis.capabilities()) {
            found.add(CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.UNSUPPORTED,
                    analysis.manifestPath(),
                    "A component asks for a technology, function or mode this deployment cannot run",
                    "Choose a combination the capabilities endpoint lists as available.",
                    "composition_code", problem.code(), "component_id", problem.componentId(),
                    "reason", problem.message()));
        }
        return found;
    }
}
