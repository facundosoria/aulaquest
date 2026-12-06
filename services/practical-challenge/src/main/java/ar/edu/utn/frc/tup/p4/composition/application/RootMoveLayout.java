package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Where each file of the project in the repository root goes when it moves to its own folder: the public files of the
 * project follow it, and its private tests follow it into the per-component layout the save, the suite map and the
 * publication expect (a Java test under {@code tests/src/} goes to {@code tests/components/<id>/src/}, a C# project
 * under {@code tests/hidden/} to {@code tests/components/<id>/hidden/}). The grading descriptor, the private references
 * and the evaluation stay where they are.
 */
@SuppressWarnings("PMD.CommentSize")
final class RootMoveLayout {

    /** Folders that never belong to a component. */
    private static final Set<String> NOT_COMPONENT_TOP = Set.of("tests", ".tpi", ".github", ".git");

    /** The private tests folder. */
    private static final String TESTS_FOLDER = "tests/";

    /** Where the Java hidden tests of a project in the root live. */
    private static final String JAVA_HIDDEN = "tests/src/";

    /** Technologies whose private tests live in a tree of their own, {@code tests/hidden/}, like C#. */
    private static final Set<String> SEPARATE_HIDDEN = Set.of("javascript", "typescript");

    /** Where the C#, JavaScript and TypeScript private tests of a project in the root live. */
    private static final String CSHARP_HIDDEN = "tests/hidden/";

    private RootMoveLayout() {
    }

    /**
     * The new path of a file when its project moves.
     * @param path the current repository path
     * @param target the new folder of the project, {@code components/<id>}
     * @param moving the component that moves
     * @param others the other components, whose files stay
     * @return the new path, empty when the file stays where it is
     */
    static Optional<String> destination(String path, String target, Component moving, List<Component> others) {
        if (path == null || path.isEmpty()) {
            return Optional.empty();
        }
        if (path.startsWith(TESTS_FOLDER)) {
            return hiddenDestination(path, moving);
        }
        if (NOT_COMPONENT_TOP.contains(top(path)) || isRepositoryMetadata(path)
                || others.stream().anyMatch(component -> component.root() != null && inside(component.root(), path))) {
            return Optional.empty();
        }
        return Optional.of(target + "/" + path);
    }

    // The per-component private layout of each technology (DraftLayout.componentPrivateRoot, ComponentGradability).
    private static Optional<String> hiddenDestination(String path, Component moving) {
        String folder = TESTS_FOLDER + "components/" + moving.id() + "/";
        String technology = moving.technologyId();
        if ("java".equals(technology) && path.startsWith(JAVA_HIDDEN)) {
            return Optional.of(folder + "src/" + path.substring(JAVA_HIDDEN.length()));
        }
        if (!path.startsWith(CSHARP_HIDDEN)) {
            return Optional.empty();
        }
        String relative = path.substring(CSHARP_HIDDEN.length());
        if (moving.function() == ExecutionFunction.FRONTEND && SEPARATE_HIDDEN.contains(technology)) {
            return Optional.of(folder + "tests/hidden/" + relative);
        }
        return "csharp".equals(technology) || SEPARATE_HIDDEN.contains(technology)
                ? Optional.of(folder + "hidden/" + relative) : Optional.empty();
    }

    private static boolean isRepositoryMetadata(String path) {
        if (path.indexOf('/') >= 0) {
            return false;
        }
        String name = path.toLowerCase(Locale.ROOT);
        return name.startsWith("license") || name.startsWith(".git");
    }

    private static String top(String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    /**
     * Tells whether a path is a folder or sits inside it.
     * @param folder the folder
     * @param path the path
     * @return true when the path is the folder or below it
     */
    static boolean inside(String folder, String path) {
        return path.equals(folder) || path.startsWith(folder + "/");
    }

    /**
     * Tells whether two folders contain one another.
     * @param first a folder
     * @param second another folder
     * @return true when one is the other or inside it
     */
    static boolean overlaps(String first, String second) {
        return inside(first, second) || inside(second, first);
    }
}
