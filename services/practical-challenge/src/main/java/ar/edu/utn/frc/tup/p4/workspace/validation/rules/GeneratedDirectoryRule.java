package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * INV-005: folders of dependencies, build output or editor state committed to the repository. Which folders are an
 * ERROR and which only a WARN is configurable. One finding is reported per folder, not per file in it.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize"})
public final class GeneratedDirectoryRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "INV-005";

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
        for (TemplateTree tree : context.trees()) {
            Set<String> reported = new HashSet<>();
            for (GitTreeEntry entry : tree.entries()) {
                String[] segments = entry.path().split("/");
                for (int index = 0; index < segments.length - 1; index++) {
                    String name = segments[index].toLowerCase(Locale.ROOT);
                    DiagnosticSeverity severity = severityOf(name, context);
                    String folder = String.join("/", java.util.Arrays.copyOfRange(segments, 0, index + 1));
                    if (severity != null && reported.add(folder)) {
                        findings.add(TemplateDiagnostic.of(severity, RULE_CODE, DiagnosticCategory.INVALID_CONTENT,
                                tree.branch(), folder, "A generated, dependency or editor folder is versioned",
                                "Remove the folder from the repository and add it to .gitignore."));
                    }
                }
            }
        }
        return findings.done();
    }

    private static DiagnosticSeverity severityOf(String folderName, ValidationContext context) {
        if (context.limits().errorDirectories().contains(folderName)) {
            return DiagnosticSeverity.ERROR;
        }
        return context.limits().warnDirectories().contains(folderName) ? DiagnosticSeverity.WARN : null;
    }
}
