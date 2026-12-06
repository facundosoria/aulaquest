package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.engine.toolchain.AngularProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.FrontendJavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.FrontendTypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Single source of truth for where the visible tests of every component of a composition live: under the component
 * root, in the visible test folder of the toolchain layout of the technology of that component, plus the paths its
 * composition entry declares. A save, the bug-fix draft and the scaffold planners ask this class instead of
 * deriving the folder each their own way.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class ComponentVisibleTests {

    /** The private tests tree of a repository, never a visible folder. */
    private static final String PRIVATE_TESTS_ROOT = "tests";

    private ComponentVisibleTests() {
    }

    /**
     * Resolves the toolchain layout of the technology a component is written in.
     * @param technologyId catalog technology
     * @param function the function of the component
     * @return the layout, or null when the technology has none
     */
    public static ProjectLayout layoutOf(String technologyId, ExecutionFunction function) {
        boolean frontend = function == ExecutionFunction.FRONTEND;
        return switch (technologyId == null ? "" : technologyId) {
            case "java" -> JavaProjectLayout.INSTANCE;
            case "csharp" -> CSharpProjectLayout.INSTANCE;
            case "javascript" -> frontend ? FrontendJavaScriptProjectLayout.INSTANCE
                    : JavaScriptProjectLayout.INSTANCE;
            case "typescript" -> frontend ? FrontendTypeScriptProjectLayout.INSTANCE
                    : TypeScriptProjectLayout.INSTANCE;
            case "angular" -> AngularProjectLayout.INSTANCE;
            default -> null;
        };
    }

    /**
     * Lists the visible test folders of the components, for a message that tells the professor where a test goes.
     * @param composition the composition of the resulting tree, may be null
     * @param editorRoot the editor root of the repository, blank when the repository root is the editor root
     * @return the folders in component order, without duplicates; empty without a composition
     */
    public static List<String> directories(CompositionDocument composition, String editorRoot) {
        List<String> directories = new ArrayList<>();
        for (Component component : componentsOf(composition)) {
            ProjectLayout layout = layoutOf(component.technologyId(), component.function());
            String root = rootOf(component);
            if (layout == null || root == null) {
                continue;
            }
            addDistinct(directories, join(editorRoot, join(root, layout.visibleTestsDirectory())));
            declaredPaths(component, root).forEach(path -> addDistinct(directories, join(editorRoot, path)));
        }
        return List.copyOf(directories);
    }

    /**
     * Whether a test source sits in the visible folder of one of the components: under the public test root of the
     * layout of its own technology, or under a path its entry declares, written in that technology and never in the
     * private tests folder of the component.
     *
     * <p>A declared path is the professor's own statement of where the visible tests of the component live, so it is
     * trusted as far as the composition validator bounds it (inside the component root, unique, never the root itself,
     * never {@code tests/}, never with {@code ..}); a file that does not look like a source of the technology of the
     * component is never admitted. Admitting it does not relax any other save rule.
     * @param composition the composition of the resulting tree, may be null
     * @param editorRoot the editor root of the repository, blank when the repository root is the editor root
     * @param filePath the repository path of the test source
     * @return true when some component admits the file as a visible test
     */
    public static boolean admits(CompositionDocument composition, String editorRoot, String filePath) {
        if (filePath == null || hasParentSegment(filePath)) {
            return false;
        }
        String path = filePath.replace('\\', '/');
        for (Component component : componentsOf(composition)) {
            ProjectLayout layout = layoutOf(component.technologyId(), component.function());
            String root = rootOf(component);
            if (layout == null || root == null || !layout.isSourceFile(path)) {
                continue;
            }
            String hidden = join(editorRoot, join(root, relativeHiddenRoot(layout)));
            if (!relativeHiddenRoot(layout).isBlank() && path.startsWith(hidden + "/")) {
                continue;
            }
            if (path.startsWith(join(editorRoot, join(root, layout.publicTestsRoot())) + "/")
                    || declaredPaths(component, root).stream().map(declared -> join(editorRoot, declared))
                            .anyMatch(declared -> path.startsWith(declared + "/"))) {
                return true;
            }
        }
        return false;
    }

    private static List<Component> componentsOf(CompositionDocument composition) {
        if (composition == null || composition.components() == null) {
            return List.of();
        }
        return composition.components().stream().filter(Objects::nonNull).toList();
    }

    // The root relative to the editor root; "." and blank are the editor root itself, null is an unusable root.
    private static String rootOf(Component component) {
        String root = component.root() == null ? "" : component.root().trim().replace('\\', '/');
        if (".".equals(root) || root.isEmpty()) {
            return "";
        }
        if (root.startsWith("/") || root.endsWith("/") || hasParentSegment(root) || isPrivate(root)) {
            return null;
        }
        return root;
    }

    // Declared visible paths: inside the component root, never in the private tests tree, no parent segments.
    private static List<String> declaredPaths(Component component, String root) {
        if (component.tests() == null) {
            return List.of();
        }
        return component.tests().stream().filter(Objects::nonNull)
                .map(CompositionDocument.VisibleTest::path).filter(Objects::nonNull)
                .map(path -> path.trim().replace('\\', '/'))
                .filter(path -> !path.isEmpty() && !path.startsWith("/") && !path.endsWith("/")
                        && !hasParentSegment(path) && !isPrivate(path))
                .filter(path -> root.isEmpty() ? !".".equals(path) : path.startsWith(root + "/"))
                .toList();
    }

    private static boolean isPrivate(String path) {
        String first = path.contains("/") ? path.substring(0, path.indexOf('/')) : path;
        return PRIVATE_TESTS_ROOT.equals(first.toLowerCase(Locale.ROOT));
    }

    private static boolean hasParentSegment(String path) {
        return List.of(path.replace('\\', '/').split("/")).contains("..");
    }

    private static String relativeHiddenRoot(ProjectLayout layout) {
        String root = layout.hiddenTestsRoot();
        String prefix = PRIVATE_TESTS_ROOT + "/";
        return root.startsWith(prefix) ? root.substring(prefix.length()) : root;
    }

    private static String join(String base, String relative) {
        if (base == null || base.isBlank()) {
            return relative;
        }
        return relative == null || relative.isBlank() ? base : base + "/" + relative;
    }

    private static void addDistinct(List<String> target, String value) {
        if (!target.contains(value)) {
            target.add(value);
        }
    }
}
