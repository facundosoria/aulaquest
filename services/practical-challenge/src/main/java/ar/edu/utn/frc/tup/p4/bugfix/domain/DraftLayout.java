package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpSourceTypes;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * How a language lays its tests out inside a bug-fixing draft, read from its {@link ProjectLayout} so no class repeats
 * a language's paths. Two shapes exist. A <em>mirrored</em> layout keeps the private tests in a tree that repeats the
 * public one under the tests wrapper (Maven: {@code src/test/java} and {@code tests/src/test/java}). A <em>separate</em>
 * layout keeps them in a tree of their own (TypeScript: {@code visible/} and {@code tests/hidden/}).
 *
 * <p>The Java layout gives exactly the values this package used before it read a layout.
 */
@SuppressWarnings("PMD.CommentSize")
public final class DraftLayout {

    /** Wrapper that holds the private tests, relative to the editor root. */
    public static final String TESTS_WRAPPER = "tests/";

    /** Maven test tree marker, the public tree of a mirrored layout. */
    private static final String MAVEN_TEST_TREE = "/src/test/";

    /** Names of the languages whose sources a layout lists, by extension. */
    private static final Map<String, String> LABELS = Map.of("java", "Java", "ts", "TypeScript",
            "js", "JavaScript", "cs", "C#");

    /** The Java layout, the default of every caller that names no language. */
    public static final DraftLayout JAVA = new DraftLayout(JavaProjectLayout.INSTANCE);

    /** Layout of the language. */
    private final ProjectLayout layout;

    /** Whether the private tree repeats the public one under the tests wrapper. */
    private final boolean mirrored;

    /** Tree of the private tests, with the wrapper and a trailing slash. */
    private final String privateTree;

    /** Whether the runner reports a case by the qualified class of a .NET source. */
    private final boolean dotNet;

    private DraftLayout(ProjectLayout projectLayout) {
        this.layout = projectLayout;
        this.dotNet = projectLayout.testSourceExtensions().contains("cs");
        String mirror = TESTS_WRAPPER + projectLayout.publicTestsRoot();
        this.mirrored = projectLayout.hiddenTestsRoot().startsWith(mirror);
        String root = mirrored ? mirror : projectLayout.hiddenTestsRoot();
        String wrapped = root.startsWith(TESTS_WRAPPER) ? root : TESTS_WRAPPER + root;
        this.privateTree = wrapped.endsWith("/") ? wrapped : wrapped + "/";
    }

    /**
     * Reads a language layout.
     * @param layout the layout of the language
     * @return the draft view of it
     */
    public static DraftLayout of(ProjectLayout layout) {
        return layout == JavaProjectLayout.INSTANCE ? JAVA : new DraftLayout(layout);
    }

    /**
     * The layout of a language a bug-fixing challenge can be written in.
     * @param language the language of the challenge, may be null
     * @return its layout, or empty for a language bug fixing does not read (SQL)
     */
    public static Optional<DraftLayout> forLanguage(ProgrammingLanguage language) {
        if (language == null) {
            return Optional.empty();
        }
        return switch (language) {
            case JAVA -> Optional.of(JAVA);
            case TYPESCRIPT -> Optional.of(of(TypeScriptProjectLayout.INSTANCE));
            case JAVASCRIPT -> Optional.of(of(JavaScriptProjectLayout.INSTANCE));
            case CSHARP -> Optional.of(of(CSharpProjectLayout.INSTANCE));
            default -> Optional.empty();
        };
    }

    /**
     * The tree that holds the private tests.
     * @return the wrapper-relative root with a trailing slash, such as {@code tests/src/test/java/} or
     *         {@code tests/hidden/}
     */
    public String privateRoot() {
        return privateTree;
    }

    /**
     * The tree that holds the visible tests.
     * @return the editor-relative root with a trailing slash
     */
    public String publicRoot() {
        return layout.publicTestsRoot() + "/";
    }

    /**
     * Name the layout gives the public tests root, for messages.
     * @return the root without a trailing slash, such as {@code src/test/java} or {@code visible}
     */
    public String publicRootName() {
        return layout.publicTestsRoot();
    }

    /**
     * Whether a path is a source file of the language, whatever its role.
     * @param path a normalized path
     * @return true when its extension belongs to the language
     */
    public boolean isSource(String path) {
        return layout.isSourceFile(path);
    }

    /**
     * Whether a path sits in the public test tree.
     * @param path a normalized path
     * @return true for a mirrored layout when the path crosses {@code /src/test/}, else when it starts with the public
     *         root
     */
    public boolean inPublicTree(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        return mirrored ? ("/" + lower).contains(MAVEN_TEST_TREE) : lower.startsWith(publicRoot());
    }

    /**
     * Whether a path is a test input: a private test under the wrapper, a file in the public tree, or a source named
     * like a test of the language.
     * @param path an editor path with either separator
     * @return true for a test input
     */
    public boolean isTestInput(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        return normalized.toLowerCase(Locale.ROOT).startsWith(TESTS_WRAPPER) || inPublicTree(normalized)
                || layout.isTestSourceName(normalized);
    }

    /**
     * Whether a path is a production source: a source of the language that is not a test input.
     * @param path an editor path with either separator
     * @return true for a production source
     */
    public boolean isProductionSource(String path) {
        return path != null && layout.isSourceFile(path) && !isTestInput(path);
    }

    /**
     * The public test root of a declared stack component.
     * @param componentRoot the folder of the component, such as {@code components/api}
     * @return the tree of its visible tests, with a trailing slash
     */
    public String componentPublicRoot(String componentRoot) {
        return componentRoot + "/" + publicRoot();
    }

    /**
     * The private test tree of a declared stack component: the tree of the language under the tests wrapper, below
     * the component folder.
     * @param componentRoot the folder of the component, such as {@code components/api}
     * @return the tree of its private tests with a trailing slash, such as
     *         {@code tests/components/api/src/test/java/}
     */
    public String componentPrivateRoot(String componentRoot) {
        return TESTS_WRAPPER + componentRoot + "/" + privateTree.substring(TESTS_WRAPPER.length());
    }

    /**
     * The name a private source goes by in a runner report, the key that tells a private case from a visible one. A
     * mirrored layout reports the dotted class name; a separate layout reports the suite as the path under the
     * wrapper, which is what the runner prints as the test file.
     * @param path a normalized path
     * @return the name, or null when the path is not a source under the private tree
     */
    public String privateSuiteName(String path) {
        return privateSuiteName(path, privateTree, TESTS_WRAPPER.length());
    }

    /**
     * The name a private source of a declared stack component goes by in a runner report. The component reports
     * the suite relative to its own project, so the folders of the component are not part of the name.
     * @param path a normalized path
     * @param componentRoot the folder of the component, such as {@code components/api}
     * @return the name, or null when the path is not a source under the private tree of the component
     */
    public String componentSuiteName(String path, String componentRoot) {
        String tree = componentPrivateRoot(componentRoot);
        return privateSuiteName(path, tree, (TESTS_WRAPPER + componentRoot + "/").length());
    }

    /**
     * The names a private source goes by in a runner report, one per suite it declares. A .NET runner reports the
     * fully qualified class, and the namespace is not in the path, so those names are read from the source. Every
     * other language reports one name per file, the one of {@link #privateSuiteName(String)}.
     * @param path a normalized path
     * @param content the content of the file
     * @return the names, empty when the path is not a source under the private tree or declares no suite
     */
    public List<String> privateSuiteNames(String path, String content) {
        if (!dotNet) {
            String name = privateSuiteName(path);
            return name == null ? List.of() : List.of(name);
        }
        if (!path.startsWith(privateTree) || !layout.isSourceFile(path)) {
            return List.of();
        }
        return List.copyOf(CSharpSourceTypes.declaredTypes(content));
    }

    /**
     * Why a test source cannot be judged by this layout, when the shape of its cases is not supported yet.
     * @param path a normalized path
     * @param content the content of the file
     * @return the reason, empty when the source is supported
     */
    public Optional<String> unsupportedTestSource(String path, String content) {
        if (dotNet && layout.isSourceFile(path) && CSharpSourceTypes.hasParameterizedCases(content)) {
            return Optional.of("parameterized MSTest cases are not supported in bug fixing yet: " + path);
        }
        return Optional.empty();
    }

    private String privateSuiteName(String path, String tree, int separateOffset) {
        if (!path.startsWith(tree) || !layout.isSourceFile(path)) {
            return null;
        }
        if (mirrored) {
            String relative = path.substring(tree.length());
            return relative.substring(0, relative.lastIndexOf('.')).replace('/', '.');
        }
        return path.substring(separateOffset);
    }

    /**
     * Label of the language of the sources, for messages.
     * @return {@code Java}, {@code TypeScript}, and so on, or the upper-cased extension when the language is unknown
     */
    public String sourceLabel() {
        return layout.testSourceExtensions().stream().sorted().filter(LABELS::containsKey).findFirst()
                .map(LABELS::get)
                .orElseGet(() -> layout.testSourceExtensions().stream().sorted().findFirst().orElse("")
                        .toUpperCase(Locale.ROOT));
    }
}
