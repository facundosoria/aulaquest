package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.application.StarterOnlyComponents;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;
import ar.edu.utn.frc.tup.p4.composition.domain.ScoringSuites;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * CMP-009: a component selected to be evaluated that no suite of {@code tests/grading.yml} scores, whether or not it
 * declares hidden or visible tests. It is the same idea as SUP-006, per component: the component is published and
 * scores 0. The composition verdict reports the same case as {@code COMPONENT_NOT_SCORED}, and both come from the
 * same validator rule. A selected component scored only by its unchanged starter hidden test, which always passes,
 * is reported by the same rule with its severity and {@code composition_code} {@code COMPONENT_STARTER_ONLY}.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionEvaluatedTestsRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-009";

    /** Composition warning of a component only its unchanged starter scores. */
    private static final String STARTER_ONLY = "COMPONENT_STARTER_ONLY";

    /** Reads the composition of the template. */
    private final CompositionAnalyzer analyzer;

    /** Resolves the severity of the rule. */
    private final CompositionSeverities severities;

    /** Answers which components the grading suites score. */
    private final ScoringSuites scoringSuites;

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
     * @param scoring answers which components the grading suites score
     */
    public CompositionEvaluatedTestsRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured,
            ScoringSuites scoring) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
        this.scoringSuites = scoring;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        if (!analysis.isSound() || analysis.evaluation() == null
                || analysis.evaluation().selectedComponents() == null) {
            return List.of();
        }
        String grading = context.text(context.tests(), ScoringSuites.GRADING_FILE).orElse(null);
        DiagnosticSeverity severity = severities.of(RULE_CODE, DiagnosticSeverity.WARN);
        List<TemplateDiagnostic> found = new ArrayList<>();
        Set<String> starterOnly = StarterOnlyComponents.of(analysis.document(), analysis.evaluation(), grading,
                path -> context.text(context.tests(), path).orElse(null));
        for (CompositionWarning warning : CompositionValidator.publicationWarnings(analysis.document(),
                analysis.evaluation(), scoringSuites.scoredBy(grading, analysis.evaluation()), starterOnly)) {
            found.add(STARTER_ONLY.equals(warning.code()) ? starterOnly(severity, analysis, warning)
                    : CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                    analysis.manifestPath(), "A component selected to be evaluated has no grading suite, so it "
                            + "does not score", "Assign a suite of tests/grading.yml to the component and add its "
                            + "hidden tests in the private evaluation.", "component_id", warning.componentId()));
        }
        return found;
    }

    // The same rule and severity: the component scores, but only through a starter that always passes.
    private static TemplateDiagnostic starterOnly(DiagnosticSeverity severity, CompositionAnalysis analysis,
            CompositionWarning warning) {
        return CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                analysis.manifestPath(), "A component selected to be evaluated is scored only by its unchanged "
                        + "starter hidden test, which always passes", "Edit the starter test or add a suite of "
                        + "tests/grading.yml with real hidden tests for the component.", "component_id",
                warning.componentId(), "composition_code", STARTER_ONLY);
    }
}
