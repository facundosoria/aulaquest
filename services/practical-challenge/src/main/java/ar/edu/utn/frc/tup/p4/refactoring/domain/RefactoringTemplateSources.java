package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Resolves the project and private-test sources a refactoring template must carry, whether its backend project sits
 * at the editor root or below a web-stack component root.
 *
 * <p>Hidden tests of a composed stack live under {@code tests/components/<component id>/}, while a root-layout
 * challenge keeps them under the hidden root the language declares. Both the draft preview and the starter baseline
 * ask this class, so neither mistakes the grading files under {@code tests/} for a regression suite.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class RefactoringTemplateSources {

    /**
     * Java private tests written without the {@code tests/} wrapper, at the editor root. The template save moves them
     * to the tests branch and never gives them to the student, and older tests branches still keep them there.
     */
    private static final String UNWRAPPED_JAVA_HIDDEN_ROOT = "src/test/java/ar/edu/utn/hidden/";

    private RefactoringTemplateSources() {
    }

    /**
     * Tells whether the files carry a nonblank private regression test source.
     * @param layout the challenge language layout
     * @param backendRoot folder of the backend project, empty for the editor root
     * @param files the files to inspect
     * @return true when a hidden test source exists
     */
    public static boolean hasPrivateRegressionTest(ProjectLayout layout, String backendRoot,
            List<WorkspaceFile> files) {
        if (layout == null || files == null) {
            return false;
        }
        List<String> hiddenRoots = hiddenTestRoots(layout, backendRoot);
        return files.stream()
                .filter(Objects::nonNull)
                .filter(file -> isPresent(file.content()))
                .map(WorkspaceFile::path)
                .filter(Objects::nonNull)
                .map(RefactoringTemplateSources::normalize)
                .filter(layout::isSourceFile)
                .anyMatch(path -> hiddenRoots.stream().anyMatch(path::startsWith));
    }

    /**
     * Lists the required files a complete draft must carry for its language layout.
     * @param layout the challenge language layout
     * @param backendRoot folder of the backend project, empty for the editor root
     * @return required paths, relative to the repository root
     */
    public static List<String> requiredDraftFiles(ProjectLayout layout, String backendRoot) {
        if (layout == null) {
            return List.of();
        }
        String root = stripTrailingSlash(normalize(backendRoot));
        List<String> paths = new ArrayList<>();
        layout.additionalRequiredFiles().stream()
                .map(relative -> resolve(root, relative))
                .forEach(paths::add);
        if (CSharpProjectLayout.INSTANCE.equals(layout)) {
            paths.add("tests/hidden/HiddenTests.csproj");
            paths.add("tests/hidden/packages.lock.json");
        }
        return List.copyOf(paths);
    }

    /**
     * Lists the required draft files that are missing or blank.
     * @param layout the challenge language layout
     * @param backendRoot folder of the backend project, empty for the editor root
     * @param files the complete draft files
     * @return missing paths, empty when the draft is complete
     */
    public static List<String> missingDraftFiles(ProjectLayout layout, String backendRoot,
            List<WorkspaceFile> files) {
        List<WorkspaceFile> safeFiles = files == null ? List.of() : files;
        return requiredDraftFiles(layout, backendRoot).stream()
                .filter(required -> safeFiles.stream().noneMatch(file -> file != null
                        && required.equals(normalize(file.path())) && isPresent(file.content())))
                .toList();
    }

    // Only folders the template save keeps out of the student repository and stores in the tests branch. The tests
    // branch starts as a copy of main, so a folder the student also receives (a component root, or hidden/ without
    // the tests/ wrapper) would count public files as private tests.
    private static List<String> hiddenTestRoots(ProjectLayout layout, String backendRoot) {
        List<String> roots = new ArrayList<>();
        addRoot(roots, layout.hiddenTestsRoot());
        addRoot(roots, componentTestsRoot(backendRoot));
        String unwrapped = directory(withoutTestsPrefix(layout.hiddenTestsRoot()));
        if (stripTrailingSlash(normalize(backendRoot)) == null && UNWRAPPED_JAVA_HIDDEN_ROOT.equals(unwrapped)) {
            roots.add(unwrapped);
        }
        return List.copyOf(roots);
    }

    private static void addRoot(List<String> roots, String path) {
        String root = directory(path);
        if (root != null && !roots.contains(root)) {
            roots.add(root);
        }
    }

    private static String withoutTestsPrefix(String path) {
        String normalized = normalize(path);
        return normalized.startsWith("tests/") ? normalized.substring("tests/".length()) : normalized;
    }

    /**
     * Tells whether the files carry a nonblank production source of the project.
     * @param layout the challenge language layout
     * @param backendRoot folder of the backend project, empty for the editor root
     * @param files the files to inspect
     * @return true when a production source exists
     */
    public static boolean hasProductionSource(ProjectLayout layout, String backendRoot, List<WorkspaceFile> files) {
        if (layout == null || files == null) {
            return false;
        }
        String root = normalize(backendRoot);
        String sourceRoot = layout.productionSourceRoot();
        if (sourceRoot == null || sourceRoot.isBlank()) {
            String mainSource = resolve(root, layout.mainSource());
            return files.stream()
                    .filter(Objects::nonNull)
                    .filter(file -> isPresent(file.content()))
                    .map(WorkspaceFile::path)
                    .filter(Objects::nonNull)
                    .map(RefactoringTemplateSources::normalize)
                    .anyMatch(mainSource::equals);
        }
        String directory = directory(resolve(root, sourceRoot));
        return directory != null && files.stream()
                .filter(Objects::nonNull)
                .filter(file -> isPresent(file.content()))
                .map(WorkspaceFile::path)
                .filter(Objects::nonNull)
                .map(RefactoringTemplateSources::normalize)
                .filter(layout::isSourceFile)
                .filter(path -> !RefactoringSourceSet.isTestPath(layout, path))
                .anyMatch(path -> path.startsWith(directory));
    }

    private static String componentTestsRoot(String backendRoot) {
        String root = stripTrailingSlash(normalize(backendRoot));
        if (root == null) {
            return null;
        }
        int slash = root.lastIndexOf('/');
        String componentId = slash < 0 ? root : root.substring(slash + 1);
        return componentId.isBlank() ? null : EvaluationDocument.HIDDEN_ROOT + componentId + "/";
    }

    private static String resolve(String root, String relative) {
        String normalizedRoot = stripTrailingSlash(root);
        String normalizedRelative = relative == null ? "" : normalize(relative).replaceAll("^/+", "");
        return normalizedRoot == null || normalizedRoot.isBlank()
                ? normalizedRelative
                : normalizedRoot + "/" + normalizedRelative;
    }

    private static String directory(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String normalized = normalize(path).replaceAll("/+$", "");
        return normalized.isBlank() ? null : normalized + "/";
    }

    private static String stripTrailingSlash(String path) {
        if (path == null) {
            return null;
        }
        String normalized = normalize(path).replaceAll("/+$", "");
        return normalized.isBlank() ? null : normalized;
    }

    private static String normalize(String path) {
        return path == null ? "" : path.replace('\\', '/');
    }

    private static boolean isPresent(String content) {
        return content != null && !content.isBlank();
    }
}
