package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.CompositionSummary;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * CMP-001: a challenge created with compositions whose repository holds more than one project, or one outside the
 * repository root, and has no manifest. Without it only the project at the root would run. A challenge created
 * before compositions is never reported.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionMissingRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-001";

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
    public CompositionMissingRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        if (!analysis.composed() || !CompositionSummary.ABSENT.equals(analysis.status())) {
            return List.of();
        }
        boolean beyondTheRoot = analysis.projects().size() > 1
                || analysis.projects().stream().anyMatch(project -> !ComponentProjects.ROOT.equals(project.root()));
        if (!beyondTheRoot) {
            return List.of();
        }
        return List.of(CompositionFindings.on(severities.of(RULE_CODE, DiagnosticSeverity.WARN), RULE_CODE,
                DiagnosticCategory.INCOMPLETE_CONFIGURATION, analysis.manifestPath(),
                "The template holds more than one project, or one outside the repository root, and has no composition"
                        + " manifest",
                "Ask for a proposal with POST composition/detected-preview, review it and save .tpi/composition.json.",
                "projects", String.valueOf(analysis.projects().size())));
    }
}
