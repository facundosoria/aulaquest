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
import java.util.List;
import java.util.stream.Collectors;

/**
 * CMP-005: the technology a component declares is not the one the repository holds in its root, for example a
 * component declared as Java over a folder with a .csproj, or as Angular over a folder without angular.json. The
 * student run would fail with the toolchain of the wrong technology.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionTechnologyRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-005";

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
    public CompositionTechnologyRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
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
            List<Project> here = analysis.descriptorProjects().stream().filter(project -> project.root().equals(root)).toList();
            boolean runs = here.stream().anyMatch(project ->
                    ComponentProjects.runs(component.technologyId(), project.technologyId()));
            if (!here.isEmpty() && !runs) {
                found.add(CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INVALID_CONTENT, root,
                        "The technology a component declares is not the one the repository holds in its root",
                        "Declare the technology of the project in that folder, or point the component at the right "
                                + "folder.",
                        "component_id", component.id(), "declared", component.technologyId(),
                        "detected", here.stream().map(Project::technologyId).distinct()
                                .collect(Collectors.joining(","))));
            }
        }
        return found;
    }
}
