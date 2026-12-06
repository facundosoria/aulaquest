package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Resolution and containment rules of the editor root subtree. */
class EditorRootPathTest {

    @Test
    void resolvesABlankRootToTheRepositoryRoot() {
        assertEquals("", EditorRootPath.resolve(properties(null)));
        assertEquals("", EditorRootPath.resolve(properties("")));
        assertEquals("", EditorRootPath.resolve(properties("   ")));
    }

    @Test
    void rejectsAbsoluteEditorRoots() {
        assertThrows(InvalidWorkspacePathException.class, () -> EditorRootPath.resolve(properties("/abs")));
        assertThrows(InvalidWorkspacePathException.class, () -> EditorRootPath.resolve(properties("\\abs")));
        assertThrows(InvalidWorkspacePathException.class, () -> EditorRootPath.resolve(properties("C:\\abs")));
    }

    @Test
    void rejectsEditorRootsThatTraverseTheirParent() {
        assertThrows(InvalidWorkspacePathException.class, () -> EditorRootPath.resolve(properties("..")));
        assertThrows(InvalidWorkspacePathException.class, () -> EditorRootPath.resolve(properties("a/../b")));
    }

    @Test
    void normalizesSeparatorsAndSurroundingSlashes() {
        assertEquals("a/b", EditorRootPath.resolve(properties("a\\b")));
        assertEquals("a/b", EditorRootPath.resolve(properties("a/b/")));
    }

    @Test
    void containsOnlyPathsUnderTheRoot() {
        assertTrue(EditorRootPath.isInside("", "anything/Main.java"));
        assertTrue(EditorRootPath.isInside("tpl", "tpl"));
        assertTrue(EditorRootPath.isInside("tpl", "tpl/src/Main.java"));
        assertTrue(EditorRootPath.isInside("tpl", "/tpl/src/Main.java"));
        assertFalse(EditorRootPath.isInside("tpl", null));
        assertFalse(EditorRootPath.isInside("tpl", "tplx/Main.java"));
        assertFalse(EditorRootPath.isInside("tpl", "other/Main.java"));
    }

    @Test
    void stripsTheRootPrefixFromAContainedPath() {
        assertEquals("src/Main.java", EditorRootPath.removeRoot("tpl", "tpl/src/Main.java"));
        assertEquals("src/Main.java", EditorRootPath.removeRoot("tpl", "/tpl/src/Main.java"));
        assertEquals("tpl/src/Main.java", EditorRootPath.removeRoot("", "tpl/src/Main.java"));
        assertEquals("tpl/src/Main.java", EditorRootPath.removeRoot(null, "tpl/src/Main.java"));
    }

    @Test
    void acceptsFilesInsideTheEditorRoot() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("tpl/src/Main.java", "class Main {}"));

        EditorRootPath.validateFilesInsideEditorRoot(properties("tpl"), files);
    }

    @Test
    void rejectsFilesOutsideTheEditorRoot() {
        List<WorkspaceFile> outside = List.of(new WorkspaceFile("other/Main.java", ""));

        assertThrows(InvalidWorkspacePathException.class,
                () -> EditorRootPath.validateFilesInsideEditorRoot(properties("tpl"), outside));
    }

    @Test
    void rejectsFilesThatTraverseTheirParent() {
        List<WorkspaceFile> escaping = List.of(new WorkspaceFile("tpl/../tests/grader.py", ""));

        assertThrows(InvalidWorkspacePathException.class,
                () -> EditorRootPath.validateFilesInsideEditorRoot(properties("tpl"), escaping));
    }

    @Test
    void rejectsFilesWithoutAPath() {
        List<WorkspaceFile> withoutPath = List.of(new WorkspaceFile(null, ""));

        assertThrows(InvalidWorkspacePathException.class,
                () -> EditorRootPath.validateFilesInsideEditorRoot(properties("tpl"), withoutPath));
    }

    private WorkspaceGitProperties properties(String editorRoot) {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot(editorRoot);
        return properties;
    }
}
