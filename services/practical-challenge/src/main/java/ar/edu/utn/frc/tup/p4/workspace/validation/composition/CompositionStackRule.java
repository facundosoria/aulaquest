package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * CMP-010: the version 1 projection of the manifest is not the stack the challenge still declares with scalars
 * (language and frontend kind). A manifest that version 1 cannot express is not compared: it is a composition
 * beyond the scalars on purpose.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CompositionStackRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "CMP-010";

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
    public CompositionStackRule(CompositionAnalyzer compositionAnalyzer, CompositionSeverities configured) {
        this.analyzer = compositionAnalyzer;
        this.severities = configured;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        CompositionAnalysis analysis = analyzer.analyze(context);
        boolean inline = context.facts().type() != null && context.facts().type().isInline();
        if (!analysis.isSound() || inline || context.facts().language() == null) {
            return List.of();
        }
        V1Projection projection = V1Projection.of(analysis.document());
        FrontendKind declared = context.facts().frontendKind() == null ? FrontendKind.NONE
                : context.facts().frontendKind();
        if (!projection.compatible()
                || projection.language() == context.facts().language() && projection.frontendKind() == declared) {
            return List.of();
        }
        return List.of(CompositionFindings.on(severities.of(RULE_CODE, DiagnosticSeverity.WARN), RULE_CODE,
                DiagnosticCategory.INVALID_CONTENT, analysis.manifestPath(),
                "The stack the manifest describes is not the one the challenge declares",
                "Change the composition, or the language and frontend of the challenge, so both say the same.",
                "declared_language", context.facts().language().name(), "declared_frontend", declared.name(),
                "manifest_language", projection.language().name(), "manifest_frontend",
                projection.frontendKind().name()));
    }
}
