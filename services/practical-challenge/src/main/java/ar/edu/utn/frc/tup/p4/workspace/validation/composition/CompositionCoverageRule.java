package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * CMP-006: a project of the repository that no component declares, so the student would neither run nor be evaluated
 * on it. It only warns: the professor may keep a folder on purpose.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionCoverageRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-006";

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
    public CompositionCoverageRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        if (!analysis.isSound()) {
            return List.of();
        }
        DiagnosticSeverity severity = severities.of(RULE_CODE, DiagnosticSeverity.WARN);
        List<TemplateDiagnostic> found = new ArrayList<>();
        for (Project project : analysis.descriptorProjects()) {
            if (!CompositionAnalyzer.covered(project, analysis.document())) {
                found.add(CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                        project.root(), "A project of the repository is not covered by any component",
                        "Add a component for it, or ignore this warning if the folder is not part of the exercise.",
                        "technology_id", project.technologyId(), "descriptor", project.descriptor()));
            }
        }
        return found;
    }
}
