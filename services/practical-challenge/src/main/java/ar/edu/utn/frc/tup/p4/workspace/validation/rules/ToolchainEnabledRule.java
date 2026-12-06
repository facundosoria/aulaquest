package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SUP-001: the language the challenge declares has no enabled toolchain in this deployment, so attempts of this
 * template could be neither provisioned nor corrected here. The source of truth is the toolchain registry.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class ToolchainEnabledRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-001";

    @Override
    public String code() {
        return RULE_CODE;
    }

    @Override
    public Stage stage() {
        return Stage.INVENTORY;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        if (context.facts().toolchainEnabled()) {
            return List.of();
        }
        return List.of(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.UNSUPPORTED, null, null,
                "The language " + context.facts().language() + " is not enabled in this deployment",
                "Ask the platform administrators to enable the toolchain, or choose a supported language."));
    }
}
