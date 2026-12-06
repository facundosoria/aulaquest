package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.dtos.validation.SafeRelativePathValidator;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.HashSet;
import java.util.List;

/**
 * Immutable project and private-test inputs of a complete editor preview.
 * @param project sources and visible tests committed as the project snapshot
 * @param tests private tests and grading config committed as the tests snapshot
 */
public record RefactoringDraftSnapshot(List<WorkspaceFile> project, List<WorkspaceFile> tests) {
    /** Copies the captured files so later editor edits cannot affect the run. */
    public RefactoringDraftSnapshot {
        project = List.copyOf(project);
        tests = List.copyOf(tests);
    }

    /** Returns the refactoring policy text the draft carries.
     * @return content of {@code tests/refactoring.yml}
     */
    public String policy() {
        return tests.stream().filter(file -> "tests/refactoring.yml".equals(file.path()))
                .findFirst().orElseThrow().content();
    }

    /** Splits the editor layout without depending on the saved tests branch.
     * @param layout enabled language layout
     * @param files complete editor snapshot
     * @return immutable Git inputs
     */
    public static RefactoringDraftSnapshot of(ProjectLayout layout, List<WorkspaceFile> files) {
        return of(layout, "", files);
    }

    /**
     * Splits the editor layout against the folder where the project lives.
     * @param layout enabled language layout
     * @param backendRoot folder of the project, empty for the editor root
     * @param files complete editor snapshot
     * @return immutable Git inputs
     */
    public static RefactoringDraftSnapshot of(ProjectLayout layout, String backendRoot, List<WorkspaceFile> files) {
        var paths = new HashSet<String>();
        var safePaths = new SafeRelativePathValidator();
        List<WorkspaceFile> normalized = files.stream().map(file -> {
            if (file == null || file.path() == null || file.content() == null) {
                throw new IllegalArgumentException("Draft files require a path and content");
            }
            String path = file.path().replace('\\', '/');
            if (path.isBlank() || path.contains(":") || !safePaths.isValid(path, null) || !paths.add(path)) {
                throw new IllegalArgumentException("Draft paths must be safe and unique");
            }
            return new WorkspaceFile(path, file.content());
        }).toList();
        require(normalized, descriptorPath(layout, backendRoot));
        require(normalized, "tests/grading.yml");
        require(normalized, "tests/refactoring.yml");
        String policy = normalized.stream().filter(file -> "tests/refactoring.yml".equals(file.path()))
                .findFirst().orElseThrow().content();
        RefactoringPolicyParser.parse(policy);
        List<String> missing = RefactoringTemplateSources.missingDraftFiles(layout, backendRoot, normalized);
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("The draft is missing " + String.join(", ", missing));
        }
        if (!RefactoringTemplateSources.hasProductionSource(layout, backendRoot, normalized)) {
            throw new IllegalArgumentException("The draft requires a production source");
        }
        if (!RefactoringTemplateSources.hasPrivateRegressionTest(layout, backendRoot, normalized)) {
            throw new IllegalArgumentException("The draft requires a private regression test");
        }
        return new RefactoringDraftSnapshot(
                normalized.stream().filter(file -> !file.path().startsWith("tests/")).toList(),
                normalized.stream().filter(file -> file.path().startsWith("tests/")).toList());
    }

    private static String descriptorPath(ProjectLayout layout, String backendRoot) {
        String root = backendRoot == null ? "" : backendRoot.replace('\\', '/').replaceAll("/+$", "");
        return root.isBlank() ? layout.projectDescriptor() : root + "/" + layout.projectDescriptor();
    }

    private static void require(List<WorkspaceFile> files, String path) {
        if (files.stream().noneMatch(file -> file.path().equals(path) && !file.content().isBlank())) {
            throw new IllegalArgumentException("The draft is missing " + path);
        }
    }
}
