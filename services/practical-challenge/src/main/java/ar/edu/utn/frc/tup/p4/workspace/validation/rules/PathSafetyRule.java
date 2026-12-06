package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * INV-001: a path that cannot be materialized safely on every platform. It extends the repository path policy with
 * what Windows refuses: reserved device names, a trailing dot or space, characters it forbids, and over-long paths.
 * The Desktop app of the student writes these files to a Windows disk.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class PathSafetyRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "INV-001";

    /** Device names Windows reserves. */
    private static final Set<String> RESERVED = Set.of("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4",
            "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8",
            "LPT9");

    /** Characters Windows does not allow in a name. */
    private static final String FORBIDDEN_CHARACTERS = "<>:\"|?*";

    /** The DEL control character. */
    private static final char DELETE = 0x7f;

    /** How to repair the finding. */
    private static final String HINT = "Rename or remove the file so it can be written on Windows, macOS and Linux.";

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
            for (GitTreeEntry entry : tree.entries()) {
                problem(entry.path(), context).ifPresent(problem -> findings.add(TemplateDiagnostic.error(RULE_CODE,
                        DiagnosticCategory.INVALID_CONTENT, tree.branch(), entry.path(), problem, HINT)));
            }
        }
        return findings.done();
    }

    private static Optional<String> problem(String path, ValidationContext context) {
        if (!RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(path)) {
            return Optional.of("The path is absolute, relative to a parent, empty-segmented or inside .git");
        }
        if (path.length() > context.limits().maxPathLength()) {
            return Optional.of("The path is longer than the supported length");
        }
        for (String segment : path.split("/")) {
            Optional<String> bad = segmentProblem(segment, context.limits().maxSegmentLength());
            if (bad.isPresent()) {
                return bad;
            }
        }
        return Optional.empty();
    }

    private static Optional<String> segmentProblem(String segment, int maxLength) {
        if (segment.length() > maxLength) {
            return Optional.of("A folder or file name is longer than the supported length");
        }
        if (segment.endsWith(".") || segment.endsWith(" ")) {
            return Optional.of("A name ends with a dot or a space, which Windows cannot keep");
        }
        for (int index = 0; index < segment.length(); index++) {
            char character = segment.charAt(index);
            if (character < ' ' || character == DELETE || FORBIDDEN_CHARACTERS.indexOf(character) >= 0) {
                return Optional.of("A name contains a control or a forbidden character");
            }
        }
        int dot = segment.indexOf('.');
        String stem = (dot < 0 ? segment : segment.substring(0, dot)).toUpperCase(Locale.ROOT);
        if (RESERVED.contains(stem)) {
            return Optional.of("A name is a reserved device name on Windows");
        }
        return Optional.empty();
    }
}
