package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SUP-006: an evaluated component that has no visible test and no hidden test. It only warns, because the professor
 * decides whether an exercise graded by other means is intended. Exercises solved inline (SQL and the like) keep
 * their checks in the answer key, so they are not asked for tests.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class TestsPresenceRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-006";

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
        if (context.facts().type() != null && context.facts().type().isInline()) {
            return List.of();
        }
        boolean visible = context.main().entries().stream().map(GitTreeEntry::path)
                .anyMatch(path -> context.facts().layout().isTestSourceName(path));
        boolean hidden = context.tests().entries().stream().map(GitTreeEntry::path)
                .anyMatch(path -> context.facts().layout().isSourceFile(path));
        if (visible || hidden) {
            return List.of();
        }
        return List.of(TemplateDiagnostic.warn(RULE_CODE, DiagnosticCategory.INCOMPLETE_CONFIGURATION, null, null,
                "No visible or hidden test was found, so the exercise cannot be graded by tests",
                "Add tests to the tests branch, or ignore this warning if the exercise is graded another way."));
    }
}
