package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * INV-002: two paths that are the same file on a case-insensitive or normalizing file system. After NFC
 * normalization and case folding they collide, so one would overwrite the other on the machine of a student.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize"})
public final class CaseCollisionRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "INV-002";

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
            Map<String, String> firstByKey = new HashMap<>();
            for (GitTreeEntry entry : tree.entries()) {
                String key = fold(entry.path());
                String first = firstByKey.putIfAbsent(key, entry.path());
                if (first != null) {
                    findings.add(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                            entry.path(), "The path collides with another one when case and Unicode form are ignored: "
                            + first, "Keep only one of the two files, or rename one so the names differ by more than case."));
                }
            }
            reportFileFolderCollisions(tree, firstByKey, findings);
        }
        return findings.done();
    }

    // Un archivo "Assets" y otro "assets/icon.txt" no pueden coexistir donde no se distingue mayúsculas: assets
    // tendría que ser archivo y carpeta a la vez.
    private static void reportFileFolderCollisions(TemplateTree tree, Map<String, String> filesByKey,
            Findings findings) {
        Set<String> reported = new HashSet<>();
        for (GitTreeEntry entry : tree.entries()) {
            String[] segments = entry.path().split("/");
            StringBuilder folder = new StringBuilder();
            for (int index = 0; index < segments.length - 1; index++) {
                folder.append(index == 0 ? "" : "/").append(segments[index]);
                String file = filesByKey.get(fold(folder.toString()));
                if (file != null && !file.equals(folder.toString()) && reported.add(file)) {
                    findings.add(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                            file, "The file has the same name as a folder when case and Unicode form are ignored: "
                            + folder, "Rename the file or the folder; they cannot coexist on Windows or macOS."));
                }
            }
        }
    }

    private static String fold(String path) {
        String composed = Normalizer.normalize(path, Normalizer.Form.NFC);
        return composed.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
    }
}
