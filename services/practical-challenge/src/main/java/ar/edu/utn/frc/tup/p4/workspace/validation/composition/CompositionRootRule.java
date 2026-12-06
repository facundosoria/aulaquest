package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * CMP-004: a component whose root does not exist in the public branch, or holds no project descriptor at all. A
 * root that holds a project of another technology is CMP-005.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionRootRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-004";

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
    public CompositionRootRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        if (!analysis.isSound()) {
            return List.of();
        }
        DiagnosticSeverity severity = severities.of(RULE_CODE, DiagnosticSeverity.ERROR);
        List<TemplateDiagnostic> found = new ArrayList<>();
        for (CompositionDocument.Component component : analysis.document().components()) {
            String root = ComponentProjects.normalize(component.root());
            boolean exists = ComponentProjects.hasFiles(analysis.mainPaths(), root);
            boolean hasProject = analysis.descriptorProjects().stream().anyMatch(project -> project.root().equals(root));
            if (!exists || !hasProject) {
                found.add(CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INVALID_CONTENT, root,
                        exists ? "The root of a component holds no project descriptor"
                                : "The root of a component does not exist in the public branch",
                        "Point the component at the folder of its project, or add the project to the repository.",
                        "component_id", component.id(), "technology_id", component.technologyId()));
            }
        }
        return found;
    }
}
