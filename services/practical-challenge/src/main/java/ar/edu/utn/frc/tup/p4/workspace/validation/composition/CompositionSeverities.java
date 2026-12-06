package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;

import org.springframework.stereotype.Component;

/**
 * Severity of each composition rule. Every rule has a default and a deployment may replace it with
 * the property {@code app.template-validation.composition-severity} keyed by the rule code, for example
 * {@code CMP-006=ERROR}.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class CompositionSeverities {

    /** Configuration of the validation. */
    private final TemplateValidationProperties properties;

    /**
     * Creates the resolver.
     * @param settings the validation configuration
     */
    public CompositionSeverities(TemplateValidationProperties settings) {
        this.properties = settings;
    }

    /**
     * Resolves the severity of a rule.
     * @param ruleCode the code of the rule, such as {@code CMP-006}
     * @param byDefault the severity the rule has unless the deployment replaces it
     * @return the configured severity, or the default
     */
    public DiagnosticSeverity of(String ruleCode, DiagnosticSeverity byDefault) {
        DiagnosticSeverity configured = properties.getCompositionSeverity().get(ruleCode);
        return configured == null ? byDefault : configured;
    }
}
