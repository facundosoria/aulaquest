package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * INV-003: entries Git can hold but the platform neither follows nor downloads: symbolic links, submodules and Git
 * LFS pointers. A symbolic link is the case Git tree copies accept silently today, so it is only caught here.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class UnsupportedEntryRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "INV-003";

    /** First bytes of a Git LFS pointer. */
    private static final String LFS_PREFIX = "version https://git-lfs.github.com/spec/v1";

    @Override
    public String code() {
        return RULE_CODE;
    }

    @Override
    public Stage stage() {
        return Stage.CONTENT;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        Findings findings = new Findings();
        for (TemplateTree tree : context.trees()) {
            for (GitTreeEntry entry : tree.entries()) {
                problem(entry, tree, context).ifPresent(problem -> findings.add(TemplateDiagnostic.error(RULE_CODE,
                        DiagnosticCategory.UNSUPPORTED, tree.branch(), entry.path(), problem,
                        "Replace the entry with a regular file that holds the content itself.")));
            }
        }
        return findings.done();
    }

    private static Optional<String> problem(GitTreeEntry entry, TemplateTree tree, ValidationContext context) {
        if (entry.isSymlink()) {
            return Optional.of("A symbolic link is not followed by the platform");
        }
        if (entry.isSubmodule()) {
            return Optional.of("A submodule is not downloaded by the platform");
        }
        if (entry.isRegularFile() && context.blob(tree, entry.path()).filter(UnsupportedEntryRule::isLfsPointer)
                .isPresent()) {
            return Optional.of("The file is a Git LFS pointer; the platform does not download LFS content");
        }
        return Optional.empty();
    }

    private static boolean isLfsPointer(byte[] content) {
        byte[] prefix = LFS_PREFIX.getBytes(StandardCharsets.US_ASCII);
        if (content.length < prefix.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (content[index] != prefix[index]) {
                return false;
            }
        }
        return true;
    }
}
