package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.StackTemplateLayout;

import java.util.List;
import java.util.Objects;

/**
 * Resolves the folder where the backend project of a challenge lives.
 *
 * <p>A web stack provisioned under components keeps its project below the backend component
 * root; a challenge without a stack, or a legacy stack challenge whose tree is still at the
 * editor root, keeps the editor root.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class BackendProjectRoot {

    private BackendProjectRoot() {
    }

    /**
     * Resolves the backend project folder.
     * @param stackId the challenge stack id, null when it names none
     * @param componentsLayout whether provisioning laid the tree under its component root
     * @param files the files at hand
     * @param editorRoot the configured editor root
     * @return the backend project folder
     */
    public static String resolve(String stackId, boolean componentsLayout, List<WorkspaceFile> files,
            String editorRoot) {
        return resolve(stackId, componentsLayout, files, editorRoot, null, null);
    }

    /**
     * Resolves the backend project folder knowing the composition of the tree. A challenge that names no stack keeps
     * its project where the composition puts the component of the challenge language: the editor root while the
     * composition keeps it at {@code .} or the tree has no composition, and its own folder (for example
     * {@code components/<id>}) once the project was moved out of the repository root to make room for another
     * component.
     * @param stackId the challenge stack id, null when it names none
     * @param componentsLayout whether provisioning laid the tree under its component root
     * @param files the files at hand
     * @param editorRoot the configured editor root
     * @param composition the composition of the tree, null when it has none
     * @param technologyId catalog technology of the challenge language, null when unknown
     * @return the backend project folder
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public static String resolve(String stackId, boolean componentsLayout, List<WorkspaceFile> files,
            String editorRoot, CompositionDocument composition, String technologyId) {
        if (stackId == null || stackId.isBlank()) {
            return movedRoot(composition, technologyId, editorRoot, files);
        }
        String nested = StackTemplateLayout.BACKEND_ROOT + "/";
        boolean underComponents = files != null && files.stream()
                .filter(Objects::nonNull)
                .map(WorkspaceFile::path)
                .anyMatch(path -> path != null && path.startsWith(nested));
        return componentsLayout || underComponents ? StackTemplateLayout.BACKEND_ROOT : editorRoot;
    }

    private static String movedRoot(CompositionDocument composition, String technologyId, String editorRoot,
            List<WorkspaceFile> files) {
        if (composition == null || composition.components() == null || technologyId == null) {
            return editorRoot;
        }
        return composition.components().stream()
                .filter(component -> component != null && technologyId.equals(component.technologyId()))
                .findFirst().map(CompositionDocument.Component::root)
                .filter(root -> !root.isBlank() && !".".equals(root) && holdsFiles(files, root))
                .map(root -> editorRoot == null || editorRoot.isBlank() ? root : editorRoot + "/" + root)
                .orElse(editorRoot);
    }

    // The composition only decides when the tree really holds the project in that folder.
    private static boolean holdsFiles(List<WorkspaceFile> files, String root) {
        return files != null && files.stream().filter(Objects::nonNull).map(WorkspaceFile::path)
                .anyMatch(path -> path != null && path.startsWith(root + "/"));
    }
}
