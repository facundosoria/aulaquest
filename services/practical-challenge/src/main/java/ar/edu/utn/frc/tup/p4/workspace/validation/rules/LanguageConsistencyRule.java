package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DetectedProject;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * SUP-007: the declared language contradicts the repository. It fires only on a clear contradiction: the descriptors
 * reveal projects of other kinds, none of the kind the language expects and not a single source file of the declared
 * language, for example a {@code pom.xml} and {@code .java} files in a C# challenge. The evidence is listed in the
 * message. A missing expected descriptor with sources present is SUP-002's business, not this rule's.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class LanguageConsistencyRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-007";

    /** Kinds of project each language expects. */
    private static final Map<ProgrammingLanguage, Set<String>> EXPECTED_KINDS = Map.of(
            ProgrammingLanguage.JAVA, Set.of("maven"),
            ProgrammingLanguage.CSHARP, Set.of("dotnet"),
            ProgrammingLanguage.JAVASCRIPT, Set.of("node"),
            ProgrammingLanguage.TYPESCRIPT, Set.of("node", "typescript", "angular"));

    /** Source extensions of each language. */
    private static final Map<ProgrammingLanguage, Set<String>> SOURCE_EXTENSIONS = Map.of(
            ProgrammingLanguage.JAVA, Set.of("java"),
            ProgrammingLanguage.CSHARP, Set.of("cs"),
            ProgrammingLanguage.JAVASCRIPT, Set.of("js", "mjs", "cjs"),
            ProgrammingLanguage.TYPESCRIPT, Set.of("ts", "tsx", "js", "mjs", "cjs"));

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
        ProgrammingLanguage language = context.facts().language();
        Set<String> expected = language == null ? null : EXPECTED_KINDS.get(language);
        if (expected == null) {
            return List.of();
        }
        List<DetectedProject> projects = ProjectDetector.detect(List.of(context.main())).stream()
                .filter(project -> !"sql".equals(project.kind())).toList();
        if (projects.isEmpty() || projects.stream().anyMatch(project -> expected.contains(project.kind()))
                || hasSources(context.main(), SOURCE_EXTENSIONS.get(language))) {
            return List.of();
        }
        Set<String> found = new TreeSet<>();
        projects.forEach(project -> found.add(project.kind() + " (" + project.descriptor() + ")"));
        return List.of(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, TemplateTree.MAIN, null,
                "The challenge declares " + language + " but the repository holds " + String.join(", ", found)
                        + " and no " + language + " source files",
                "Fix the language of the challenge or upload the template of the right language."));
    }

    private static boolean hasSources(TemplateTree tree, Set<String> extensions) {
        for (GitTreeEntry entry : tree.entries()) {
            if (entry.isRegularFile() && extensions.contains(FileNames.extensionOf(entry.path()))) {
                return true;
            }
        }
        return false;
    }
}
