package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * INV-004: the template exceeds a configured bound: number of files, size of a file, total size, or folder depth.
 * Nothing is truncated silently: the repository is rejected so the student never receives a partial copy.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidLiteralsInIfCondition", "PMD.CommentSize"})
public final class LimitsRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "INV-004";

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
        ValidationLimits limits = context.limits();
        for (TemplateTree tree : context.trees()) {
            long total = 0;
            for (GitTreeEntry entry : tree.entries()) {
                total += entry.sizeBytes() == null ? 0 : entry.sizeBytes();
                checkEntry(tree, entry, limits, findings);
            }
            checkTotals(tree, total, limits, findings);
        }
        return findings.done();
    }

    private static void checkEntry(TemplateTree tree, GitTreeEntry entry, ValidationLimits limits,
            Findings findings) {
        if (entry.sizeBytes() != null && entry.sizeBytes() > limits.maxFileBytes()) {
            findings.add(error(tree, entry.path(), "The file is larger than " + limits.maxFileBytes()
                    + " bytes", "Remove it or move the large data out of the exercise."));
        }
        if (depth(entry.path()) > limits.maxDepth()) {
            findings.add(error(tree, entry.path(), "The path is nested deeper than " + limits.maxDepth()
                    + " folders", "Flatten the folder structure."));
        }
    }

    private static void checkTotals(TemplateTree tree, long total, ValidationLimits limits, Findings findings) {
        if (tree.entries().size() > limits.maxFiles()) {
            findings.add(error(tree, null, "The branch has " + tree.entries().size() + " files; the limit is "
                    + limits.maxFiles(), "Remove generated files and keep only the exercise sources."));
        }
        if (total > limits.maxTotalBytes()) {
            findings.add(error(tree, null, "The branch weighs " + total + " bytes; the limit is "
                    + limits.maxTotalBytes(), "Remove binaries, datasets or generated files."));
        }
    }

    private static int depth(String path) {
        int depth = 0;
        for (int index = 0; index < path.length(); index++) {
            if (path.charAt(index) == '/') {
                depth++;
            }
        }
        return depth;
    }

    private static TemplateDiagnostic error(TemplateTree tree, String path, String message, String hint) {
        return TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(), path, message,
                hint);
    }
}
