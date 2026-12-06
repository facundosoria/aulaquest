package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SUP-002: pieces the project layout of the language requires and the commits lack. The list comes from the same
 * completeness rule that the content status already uses, so the two never disagree about what is missing.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class RequiredFilesRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-002";

    @Override
    public String code() {
        return RULE_CODE;
    }

    @Override
    public Stage stage() {
        return Stage.STRUCTURE;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        Findings findings = new Findings();
        for (String missing : context.missingContent()) {
            findings.add(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION, null, null,
                    "A piece the exercise needs is missing: " + missing,
                    "Add it to the repository; the layout of the language defines where it goes."));
        }
        return findings.done();
    }
}
