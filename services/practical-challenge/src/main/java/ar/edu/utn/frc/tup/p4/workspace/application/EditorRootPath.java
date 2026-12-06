package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import java.nio.file.Path;
import java.util.List;

/**
 * Resolves and enforces the editor root: the subtree of the repository the
 * editor is allowed to read from and write to.
 */
final class EditorRootPath {

    /**
     * Length of a Windows drive prefix, for example {@code C:}.
     */
    private static final int WINDOWS_DRIVE_PREFIX_LENGTH = 2;

    /**
     * Index of the drive separator inside a Windows drive prefix.
     */
    private static final int WINDOWS_DRIVE_SEPARATOR_INDEX = 1;

    /**
     * Separator that ends a Windows drive prefix.
     */
    private static final char WINDOWS_DRIVE_SEPARATOR = ':';

    /**
     * Path segment that points to the parent directory.
     */
    private static final String PARENT_SEGMENT = "..";

    private EditorRootPath() {
    }

    static String resolve(WorkspaceGitProperties properties) {
        String configured = properties.getEditorRoot();
        if (configured == null || configured.isBlank()) {
            return "";
        }
        Path path = Path.of(configured);
        if (isAbsolute(configured, path)) {
            throw new InvalidWorkspacePathException("The editor root path must be relative: " + configured);
        }
        for (Path segment : path) {
            if (PARENT_SEGMENT.equals(segment.toString())) {
                throw new InvalidWorkspacePathException(
                        "The editor root path must not traverse its parent: " + configured);
            }
        }
        return configured.replace('\\', '/').replaceAll("^/+", "").replaceAll("/+$", "");
    }

    static boolean isInside(String editorRoot, String filePath) {
        if (filePath == null) {
            return false;
        }
        String normalized = filePath.replace('\\', '/').replaceAll("^/+", "");
        return editorRoot.isEmpty() || normalized.equals(editorRoot) || normalized.startsWith(editorRoot + "/");
    }

    static String removeRoot(String editorRoot, String filePath) {
        if (editorRoot == null || editorRoot.isBlank()) {
            return filePath;
        }
        String normalized = filePath.replace('\\', '/').replaceAll("^/+", "");
        return normalized.substring(editorRoot.length() + 1);
    }

    /**
     * Rejects a payload path that would land outside the editor root: a path
     * that is not under the root, or one that carries a {@code ..} segment,
     * which {@link #isInside} does not resolve and would otherwise let a
     * literal prefix match (for example {@code template/../tests/grader.py}).
     * @param properties the module properties that carry the editor root
     * @param files the files sent by the editor
     */
    static void validateFilesInsideEditorRoot(WorkspaceGitProperties properties, List<WorkspaceFile> files) {
        String editorRoot = resolve(properties);
        for (WorkspaceFile file : files) {
            String filePath = file.path();
            if (filePath == null || hasParentSegment(filePath) || !isInside(editorRoot, filePath)) {
                throw new InvalidWorkspacePathException("The file path is outside the editor root: " + filePath);
            }
        }
    }

    private static boolean hasParentSegment(String filePath) {
        for (String segment : filePath.replace('\\', '/').split("/")) {
            if (PARENT_SEGMENT.equals(segment)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAbsolute(String configured, Path path) {
        return path.isAbsolute()
                || configured.startsWith("/")
                || configured.startsWith("\\")
                || hasWindowsDrivePrefix(configured);
    }

    private static boolean hasWindowsDrivePrefix(String configured) {
        return configured.length() >= WINDOWS_DRIVE_PREFIX_LENGTH
                && configured.charAt(WINDOWS_DRIVE_SEPARATOR_INDEX) == WINDOWS_DRIVE_SEPARATOR;
    }
}
