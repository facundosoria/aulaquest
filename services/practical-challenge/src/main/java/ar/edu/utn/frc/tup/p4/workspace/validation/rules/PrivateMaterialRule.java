package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SUP-003: private material on the public branch. Hidden tests, the grading descriptor and the reference solution
 * must live on the tests branch only, because main is what the student receives. This is the check the
 * certification has always made; it is the same predicate, now reported with the offending paths.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class PrivateMaterialRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-003";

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
        Findings findings = new Findings();
        TemplateTree main = context.main();
        for (GitTreeEntry entry : main.entries()) {
            if (WorkspaceService.isPrivateTemplatePath(entry.path(), context.facts().editorRoot())) {
                findings.add(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, main.branch(),
                        entry.path(), "Private material is on the public branch, which students receive",
                        "Move hidden tests, grading.yml and the reference solution to the tests branch."));
            }
        }
        return findings.done();
    }
}
