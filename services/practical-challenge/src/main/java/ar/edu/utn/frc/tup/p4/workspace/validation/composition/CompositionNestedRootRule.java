package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * CMP-011: the root of a component lies inside the folder of another project and holds no project of its own,
 * which is the usual mistake of pointing a component at a source folder instead of at its project.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionNestedRootRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-011";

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
    public CompositionNestedRootRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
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
        for (CompositionDocument.Component component : analysis.document().components()) {
            String root = ComponentProjects.normalize(component.root());
            boolean own = analysis.descriptorProjects().stream().anyMatch(project -> project.root().equals(root));
            Project holder = own ? null : analysis.descriptorProjects().stream()
                    .filter(project -> inside(root, project.root()))
                    .max(Comparator.comparingInt(project -> project.root().length())).orElse(null);
            if (holder != null) {
                found.add(CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INVALID_CONTENT, root,
                        "The root of a component lies inside another project of the repository",
                        "Point the component at the folder of its project descriptor.",
                        "component_id", component.id(), "inside", holder.root(),
                        "technology_id", holder.technologyId()));
            }
        }
        return found;
    }

    private static boolean inside(String root, String holder) {
        return !root.equals(holder) && (ComponentProjects.ROOT.equals(holder) || root.startsWith(holder + "/"));
    }
}
