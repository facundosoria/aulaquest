package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * INV-007: binary and non-UTF-8 files are recorded, never dropped in silence. Each one is reported as information
 * with its size and object id; the size limit of INV-004 still applies to it.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class BinaryFileRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "INV-007";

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
                if (BinaryFiles.isBinary(entry, context.blob(tree, entry.path()).orElse(null))) {
                    findings.add(TemplateDiagnostic.info(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                            entry.path(), "Binary or non-UTF-8 file, " + entry.sizeBytes() + " bytes, object "
                            + entry.blobSha()));
                }
            }
        }
        return findings.done();
    }
}
