package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VisibleTest;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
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
 * CMP-008: tests a component declares that are not in the repository: a visible test path that does not exist in
 * the public branch, or hidden tests whose path does not exist under the private branch. The hidden paths are
 * never named; the finding counts them.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionTestPathsRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-008";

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
    public CompositionTestPathsRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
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
        List<TemplateDiagnostic> found = new ArrayList<>(visibleMissing(analysis, severity));
        found.addAll(hiddenMissing(analysis, severity));
        return found;
    }

    private static List<TemplateDiagnostic> visibleMissing(CompositionAnalysis analysis, DiagnosticSeverity severity) {
        List<TemplateDiagnostic> found = new ArrayList<>();
        for (CompositionDocument.Component component : analysis.document().components()) {
            for (VisibleTest test : component.tests() == null ? List.<VisibleTest>of() : component.tests()) {
                if (test != null && test.path() != null
                        && !ComponentProjects.exists(ComponentProjects.normalize(test.path()), analysis.mainPaths())) {
                    found.add(CompositionFindings.on(severity, RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                            test.path(), "A visible test of a component does not exist in the public branch",
                            "Add the test sources at that path, or correct the path in the manifest.",
                            "component_id", component.id(), "test_id", test.id()));
                }
            }
        }
        return found;
    }

    private static List<TemplateDiagnostic> hiddenMissing(CompositionAnalysis analysis, DiagnosticSeverity severity) {
        List<TemplateDiagnostic> found = new ArrayList<>();
        if (analysis.evaluation() == null || analysis.evaluation().components() == null) {
            return found;
        }
        for (ComponentEvaluation evaluated : analysis.evaluation().components()) {
            long missing = missingHidden(evaluated, analysis.hiddenPaths());
            if (missing > 0) {
                found.add(CompositionFindings.onTests(severity, RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION,
                        EvaluationDocument.PATH, "Hidden tests of a component are not on the tests branch",
                        "Add the hidden test sources under tests/components/<component id>/ of the tests branch.",
                        "component_id", evaluated.componentId(), "missing_count", String.valueOf(missing)));
            }
        }
        return found;
    }

    private static long missingHidden(ComponentEvaluation evaluated, List<String> hiddenPaths) {
        if (evaluated == null || evaluated.hiddenTests() == null) {
            return 0;
        }
        return evaluated.hiddenTests().stream().filter(test -> test != null && test.path() != null
                && !ComponentProjects.exists(test.path(), hiddenPaths)).count();
    }
}
