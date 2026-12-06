package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Places the files of a web stack template under the folder of its component. The template repository is written
 * with its project at its own root ({@code project_root} {@code .} of the stack contract), and the draft receives
 * it at {@code components/<id>}, so the root of the component in the composition is that folder. Nothing already in
 * the draft is overwritten.
 * <p>
 * A template may also stage example files under {@code examples/}, mirroring the project root. They are not part
 * of the project that is copied by default: a component receives {@code examples/src/main/...} as
 * {@code src/main/...} only when its authoring request asks for examples ({@code include_examples}), so the
 * decision never enters the composition document. A template without examples is not an error, it simply
 * contributes none.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName", "PMD.AvoidLiteralsInIfCondition"})
public final class StackTemplateScaffold {

    /** Code of a template that lacks the files its toolchain layout requires. */
    static final String LAYOUT_INCOMPLETE = "TEMPLATE_LAYOUT_INCOMPLETE";

    /** Code of a template file that would overwrite a draft file. */
    static final String PATH_EXISTS = "PATH_EXISTS";

    /** Field of the diagnostics that names the stack. */
    private static final String STACK_FIELD = "stack_id";

    /** Folder where a template stages the example files a component may receive at its own root. */
    private static final String EXAMPLES = "examples/";

    /** The staging folder by name, without the separator, for the segment rules. */
    private static final String EXAMPLES_FOLDER = "examples";

    /** The same folder inside a component subtree, like the {@code frontend/} of a frontend stack. */
    private static final String NESTED_EXAMPLES = "/examples/";

    private StackTemplateScaffold() {
    }

    /**
     * The files to add, or why they cannot be.
     * @param files the files under the component folder, sorted by path; empty when refused
     * @param diagnostics the reasons it was refused; empty when the files can be added
     */
    public record Result(List<WorkspaceFile> files, List<ScaffoldDiagnostic> diagnostics) {

        /** Copies the lists. */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
        public Result {
            files = List.copyOf(files);
            diagnostics = List.copyOf(diagnostics);
        }
    }

    /**
     * Places the template under a component folder, without its examples.
     * @param root the component folder, such as {@code components/api}
     * @param templateFiles the public files of the template, paths relative to its root
     * @param draftPaths every path of the draft
     * @param requiredFiles files, relative to the component, its toolchain layout requires
     * @return the files to add, or the refusal
     */
    public static Result place(String root, List<WorkspaceFile> templateFiles, Set<String> draftPaths,
            List<String> requiredFiles) {
        return place(root, templateFiles, draftPaths, requiredFiles, false);
    }

    /**
     * Places the template under a component folder, optionally with the examples it stages.
     * @param root the component folder, such as {@code components/api}
     * @param templateFiles the public files of the template, paths relative to its root
     * @param draftPaths every path of the draft
     * @param requiredFiles files, relative to the component, its toolchain layout requires
     * @param includeExamples whether the files staged under {@code examples/} are copied to the component root
     * @return the files to add, or the refusal
     */
    public static Result place(String root, List<WorkspaceFile> templateFiles, Set<String> draftPaths,
            List<String> requiredFiles, boolean includeExamples) {
        List<WorkspaceFile> project = projectFiles(root, templateFiles);
        List<WorkspaceFile> placed = files(root, templateFiles, includeExamples);
        Set<String> relative = Set.copyOf(project.stream().map(file -> file.path().substring(root.length() + 1))
                .toList());
        List<String> missing = requiredFiles.stream().filter(path -> !relative.contains(path)).toList();
        if (project.isEmpty() || !missing.isEmpty()) {
            return refused(LAYOUT_INCOMPLETE, project.isEmpty() ? "The pinned template has no public files"
                    : "The pinned template lacks required files: " + String.join(", ", missing));
        }
        Set<String> taken = draftPaths.stream().map(path -> path.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        List<String> existing = placed.stream().map(WorkspaceFile::path)
                .filter(path -> taken.contains(path.toLowerCase(Locale.ROOT))).toList();
        if (!existing.isEmpty()) {
            return refused(PATH_EXISTS, existing.size() + " file(s) of the template already exist in the draft and "
                    + "are never overwritten (names are compared ignoring case), for example " + existing.get(0));
        }
        return new Result(placed, List.of());
    }

    /**
     * Places the project files of a template under a component folder, without the examples it stages.
     * @param root the component folder, such as {@code components/api}, or empty for the repository root
     * @param templateFiles the public files of the template, paths relative to its root
     * @return the project files under the component folder, in template order
     */
    public static List<WorkspaceFile> projectFiles(String root, List<WorkspaceFile> templateFiles) {
        return templateFiles.stream()
                .filter(file -> file.path() != null && !isExample(file.path()))
                .filter(file -> RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(file.path()))
                .map(file -> under(root, file))
                .toList();
    }

    /**
     * Places the files of a template under a component folder: its project files, plus, when asked, the example
     * files it stages under {@code examples/} at the paths they mirror. A template without examples adds none, and
     * an example that mirrors a project file is not added twice.
     * @param root the component folder, such as {@code components/api}, or empty for the repository root
     * @param templateFiles the public files of the template, paths relative to its root
     * @param includeExamples whether the files staged under {@code examples/} are copied to the component root
     * @return the files under the component folder, sorted by path
     */
    public static List<WorkspaceFile> files(String root, List<WorkspaceFile> templateFiles,
            boolean includeExamples) {
        List<WorkspaceFile> project = projectFiles(root, templateFiles);
        Set<String> projectPaths = project.stream().map(WorkspaceFile::path).collect(Collectors.toSet());
        List<WorkspaceFile> placed = new ArrayList<>(project);
        examples(root, templateFiles, includeExamples).stream()
                .filter(file -> !projectPaths.contains(file.path())).forEach(placed::add);
        placed.sort(Comparator.comparing(WorkspaceFile::path));
        return placed;
    }

    /**
     * Reads the examples of a template as component files: the {@code examples/} folder is removed so the staged
     * file lands at the path it mirrors, and the same path policy the project files obey applies to the result. The
     * read caps already applied to the template files bound both sets.
     *
     * <p>A component of a frontend stack reads its template under {@code frontend/}, so its examples sit at
     * {@code frontend/examples/...} and only the folder itself is dropped: the path keeps its leading segment.</p>
     * @param root the component folder, or empty for the repository root
     * @param templateFiles the public files of the template, paths relative to its root
     * @param includeExamples whether examples were asked for
     * @return the example files under the component folder, unsorted
     */
    private static List<WorkspaceFile> examples(String root, List<WorkspaceFile> templateFiles,
            boolean includeExamples) {
        if (!includeExamples) {
            return List.of();
        }
        return templateFiles.stream().filter(file -> file.path() != null && isExample(file.path()))
                .map(file -> new WorkspaceFile(mirrored(file.path()), file.content()))
                .filter(file -> RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(file.path()))
                .filter(file -> !isPrivate(file.path()))
                .map(file -> under(root, file))
                .toList();
    }

    private static WorkspaceFile under(String root, WorkspaceFile file) {
        return new WorkspaceFile(root.isEmpty() ? file.path() : root + "/" + file.path(), file.content());
    }

    // Only the staging folder counts: the first segment, or the second one when the component lives in a subtree such
    // as `frontend/`. A deeper `examples` segment is an ordinary package (`src/main/java/com/acme/examples/…`) and
    // must never be mistaken for the staging folder.
    private static boolean isExample(String path) {
        String[] segments = path.split("/");
        if (segments.length < 2) {
            return false;
        }
        return EXAMPLES_FOLDER.equals(segments[0])
                || (segments.length > 2 && EXAMPLES_FOLDER.equals(segments[1]));
    }

    // The mirrored path is the one that lands in the component, so the private rules are applied there: an example
    // staged as `examples/tests/x.java` would otherwise be delivered as `tests/x.java`.
    private static boolean isPrivate(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.startsWith("tests/") || lower.startsWith(".tpi/") || lower.startsWith(".git/")) {
            return true;
        }
        for (String segment : lower.split("/")) {
            if (".tpi".equals(segment) || ".git".equals(segment)) {
                return true;
            }
        }
        return lower.endsWith("grading.yml");
    }

    // The examples folder is removed wherever it sits, so `examples/src/x` and `frontend/examples/src/x` both land at
    // the path they mirror inside the component.
    private static String mirrored(String path) {
        return path.startsWith(EXAMPLES) ? path.substring(EXAMPLES.length())
                : path.replaceFirst(NESTED_EXAMPLES, "/");
    }

    private static Result refused(String code, String message) {
        return new Result(List.of(), List.of(new ScaffoldDiagnostic(code, STACK_FIELD, null, message, true)));
    }
}
