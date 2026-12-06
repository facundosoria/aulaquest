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
 * CMP-002: the composition manifest or the private evaluation cannot be read: it is larger than the parser accepts,
 * it is not UTF-8, it is not a JSON object or it has members the schema does not know. The reason is a fixed text
 * of the composition parser, never a quote of the file. A file that could not be read in this validation is only
 * a warning, because that is not a problem of the template.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionReadableRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-002";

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
        return Stage.CONTENT;
    }

    /**
     * Creates the rule.
     * @param compositionAnalyzer reads the composition of the template
     * @param configured resolves the severity of the rule
     */
    public CompositionReadableRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        List<TemplateDiagnostic> found = new ArrayList<>();
        for (CompositionDiagnostic problem : analysis.manifestProblems()) {
            found.add(finding(problem, false, analysis.manifestPath(), "composition manifest"));
        }
        for (CompositionDiagnostic problem : analysis.evaluationProblems()) {
            found.add(finding(problem, true, EvaluationDocument.PATH, "private evaluation"));
        }
        return found;
    }

    private TemplateDiagnostic finding(CompositionDiagnostic problem, boolean isPrivate, String path, String what) {
        boolean unread = CompositionAnalyzer.CODE_UNREAD.equals(problem.code());
        DiagnosticSeverity severity = severities.of(RULE_CODE, unread ? DiagnosticSeverity.WARN
                : DiagnosticSeverity.ERROR);
        DiagnosticCategory category = unread ? DiagnosticCategory.INCOMPLETE_CONFIGURATION
                : DiagnosticCategory.INVALID_CONTENT;
        String message = "The " + what + " cannot be read as a composition";
        String hint = "Fix the file; validate it with POST composition/validate-draft before saving.";
        return isPrivate
                ? CompositionFindings.onTests(severity, RULE_CODE, category, path, message, hint,
                        "composition_code", problem.code(), "reason", problem.message())
                : CompositionFindings.on(severity, RULE_CODE, category, path, message, hint,
                        "composition_code", problem.code(), "reason", problem.message());
    }
}
