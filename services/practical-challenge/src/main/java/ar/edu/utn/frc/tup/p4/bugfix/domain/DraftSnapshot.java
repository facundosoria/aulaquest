package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentVisibleTests;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * A complete authoring draft split by role: production sources, visible tests,
 * private tests and grading configuration. The split follows the canonical
 * layout, so every consumer agrees on what is a test and what is code.
 *
 * @param production files compiled as application code
 * @param visibleTests tests under the Maven test tree, visible to students
 * @param privateTests files under the tests wrapper, including the grading configuration
 * @param privateClasses names of the private suites, as a runner reports them: the fully qualified class name of a
 *        mirrored layout, the test file under the wrapper of a separate one
 * @param digest SHA-256 of the canonical content of the whole snapshot
 * @param layout how the language lays its tests out, Java when null
 */
@SuppressWarnings("PMD.CommentSize")
public record DraftSnapshot(List<WorkspaceFile> production, List<WorkspaceFile> visibleTests,
        List<WorkspaceFile> privateTests, List<String> privateClasses, String digest, DraftLayout layout) {

    /** Grading configuration path inside the tests wrapper. */
    public static final String GRADING_FILE = "tests/grading.yml";

    /** Wrapper that holds the private tests, relative to the editor root. */
    public static final String TESTS_WRAPPER = "tests/";

    /** Instructor reference solutions, private and never a test source. */
    private static final String REFERENCE_ROOT = TESTS_WRAPPER + "reference/";

    /** Folder of the stack components of a composed challenge. */
    private static final String COMPONENTS_ROOT = "components/";

    /** Technologies of a frontend whose hidden tests run with Vitest, so a report names them by file. */
    private static final java.util.Set<String> VITEST_FRONTENDS = java.util.Set.of("javascript", "typescript");

    /** File names Vitest runs. */
    private static final List<String> FRONTEND_TEST_SUFFIXES = List.of(".test.ts", ".spec.ts", ".test.js",
            ".spec.js");

    /**
     * Copies the lists so the snapshot stays immutable.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public DraftSnapshot {
        production = List.copyOf(production);
        visibleTests = List.copyOf(visibleTests);
        privateTests = List.copyOf(privateTests);
        privateClasses = List.copyOf(privateClasses);
        layout = layout == null ? DraftLayout.JAVA : layout;
    }

    /**
     * Splits files by role without judging completeness.
     * @param files every file of the draft
     * @return the split snapshot
     */
    public static DraftSnapshot of(List<WorkspaceFile> files) {
        return of(DraftLayout.JAVA, files);
    }

    /**
     * Splits files by role for a language, without judging completeness.
     * @param layout how the language lays its tests out
     * @param files every file of the draft
     * @return the split snapshot
     */
    public static DraftSnapshot of(DraftLayout layout, List<WorkspaceFile> files) {
        List<WorkspaceFile> production = new ArrayList<>();
        List<WorkspaceFile> visible = new ArrayList<>();
        List<WorkspaceFile> hidden = new ArrayList<>();
        List<String> classes = new ArrayList<>();
        List<String> componentRoots = new ArrayList<>(declaredComponentRoots(files));
        evaluatedBackendRoots(files).stream().filter(root -> !componentRoots.contains(root))
                .forEach(componentRoots::add);
        List<String> frontendTestRoots = evaluatedFrontendTestRoots(files);
        for (WorkspaceFile file : files) {
            String path = normalize(file.path());
            if (path.toLowerCase(Locale.ROOT).startsWith(TESTS_WRAPPER)) {
                hidden.add(new WorkspaceFile(path, file.content()));
                List<String> suites = privateSuitesOf(layout, path, file.content(), componentRoots);
                classes.addAll(suites.isEmpty() ? frontendSuitesOf(path, frontendTestRoots) : suites);
            } else if (layout.isTestInput(path)) {
                visible.add(new WorkspaceFile(path, file.content()));
            } else {
                production.add(new WorkspaceFile(path, file.content()));
            }
        }
        return new DraftSnapshot(production, visible, hidden, classes.stream().sorted().toList(), digestOf(files),
                layout);
    }

    private static List<String> privateSuitesOf(DraftLayout layout, String path, String content,
            List<String> componentRoots) {
        List<String> suites = layout.privateSuiteNames(path, content);
        for (int i = 0; suites.isEmpty() && i < componentRoots.size(); i++) {
            String suite = layout.componentSuiteName(path, componentRoots.get(i));
            suites = suite == null ? suites : List.of(suite);
        }
        return suites;
    }

    /**
     * The name a hidden test of an evaluated JavaScript or TypeScript frontend goes by in a runner report: Vitest
     * prints the test file relative to the tests root of the component ({@code tests/components/<id>/}).
     * @param path a normalized path
     * @param frontendTestRoots tests roots of the evaluated frontend components
     * @return the name, empty when the path is not a test file of one of them
     */
    private static List<String> frontendSuitesOf(String path, List<String> frontendTestRoots) {
        String lower = path.toLowerCase(Locale.ROOT);
        boolean testFile = FRONTEND_TEST_SUFFIXES.stream().anyMatch(lower::endsWith);
        return frontendTestRoots.stream().filter(root -> testFile && path.startsWith(root))
                .map(root -> path.substring(root.length())).limit(1).toList();
    }

    /**
     * Lists what a complete draft still lacks and which test sources sit outside the canonical trees.
     * @return actionable problems, empty when the draft can run
     */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (production.stream().noneMatch(file -> layout.isSource(file.path()))) {
            problems.add("at least one production " + layout.sourceLabel() + " source");
        }
        if (privateClasses.isEmpty()) {
            problems.add(layout.privateRoot() + " (at least one private test)");
        }
        if (privateTests.stream().noneMatch(file -> GRADING_FILE.equalsIgnoreCase(file.path())
                && !file.content().isBlank())) {
            problems.add(GRADING_FILE);
        }
        visibleTests.stream().map(WorkspaceFile::path)
                .filter(path -> !layout.inPublicTree(path))
                .forEach(path -> problems.add("test source outside " + layout.publicRootName() + ": " + path));
        java.util.stream.Stream.concat(visibleTests.stream(), privateTests.stream())
                .map(file -> layout.unsupportedTestSource(file.path(), file.content()))
                .flatMap(java.util.Optional::stream).forEach(problems::add);
        return problems;
    }

    /**
     * Returns Java test inputs outside the canonical public and private trees. A path with a parent segment
     * ({@code ..}) is always misplaced, even when it starts with a canonical or declared root: the prefix would
     * otherwise let it climb out of the folder it appears to be inside.
     * @return misplaced test paths
     */
    public List<String> misplacedTests() {
        List<String> componentRoots = declaredComponentRoots(production);
        CompositionDocument composition = compositionOf(production);
        List<String> componentTestRoots = java.util.stream.Stream.concat(componentRoots.stream().flatMap(root ->
                java.util.stream.Stream.of(layout.componentPublicRoot(root), layout.componentPrivateRoot(root))),
                evaluatedTestRoots(production, privateTests)).toList();
        return java.util.stream.Stream.concat(visibleTests.stream(), privateTests.stream())
                .map(WorkspaceFile::path).filter(layout::isSource)
                .filter(path -> hasParentSegment(path) || !(insideAnAllowedTree(path, componentTestRoots)
                        || ComponentVisibleTests.admits(composition, "", path)))
                .toList();
    }

    /**
     * Groups by component the misplaced Java tests that sit under {@code tests/components/<id>/} of a component the
     * composition declares but the evaluation does not select. Those are not a wrong location: the component is
     * simply out of the evaluation, so a caller can tell the professor to select it again. A path with a parent
     * segment, a folder of a component the composition does not declare and any evaluation that cannot be read
     * stay plain misplaced tests.
     * @return the paths by component id in path order; empty when nothing qualifies
     */
    public java.util.Map<String, List<String>> testsOfUnselectedComponents() {
        CompositionDocument composition = compositionOf(production);
        List<WorkspaceFile> all = new ArrayList<>(production);
        all.addAll(privateTests);
        EvaluationDocument evaluation = evaluationOf(all);
        if (composition == null || composition.components() == null || evaluation == null
                || evaluation.selectedComponents() == null) {
            return java.util.Map.of();
        }
        java.util.Set<String> declared = composition.components().stream().filter(java.util.Objects::nonNull)
                .map(CompositionDocument.Component::id).filter(id -> id != null && !id.isBlank())
                .collect(java.util.stream.Collectors.toSet());
        return misplacedTests().stream().filter(path -> !hasParentSegment(path))
                .filter(path -> hiddenComponentOf(path) != null && declared.contains(hiddenComponentOf(path))
                        && !evaluation.selectedComponents().contains(hiddenComponentOf(path)))
                .collect(java.util.stream.Collectors.groupingBy(DraftSnapshot::hiddenComponentOf,
                        java.util.TreeMap::new, java.util.stream.Collectors.toList()));
    }

    // The id of the folder tests/components/<id>/ a path is under, null for any other path.
    private static String hiddenComponentOf(String path) {
        if (!path.startsWith(EvaluationDocument.HIDDEN_ROOT)) {
            return null;
        }
        String below = path.substring(EvaluationDocument.HIDDEN_ROOT.length());
        int slash = below.indexOf('/');
        return slash > 0 ? below.substring(0, slash) : null;
    }

    /**
     * Whether a test path sits in a tree where tests are allowed: the Maven test tree, the private tests folder,
     * the private reference folder, or the public or private test tree of a declared stack component.
     *
     * @param path normalized repository path
     * @param componentTestRoots test roots of the declared stack components
     * @return true when the path is under one of those trees
     */
    private boolean insideAnAllowedTree(String path, List<String> componentTestRoots) {
        return path.startsWith(layout.publicRoot()) || path.startsWith(layout.privateRoot())
                || path.startsWith(REFERENCE_ROOT)
                || componentTestRoots.stream().anyMatch(path::startsWith);
    }

    /**
     * Whether a path climbs out of its folder with a {@code ..} segment. The check runs on the normalized path, so
     * a backslash separator is read like a slash.
     *
     * @param path normalized repository path
     * @return true when some segment is exactly {@code ..}
     */
    private static boolean hasParentSegment(String path) {
        return List.of(path.split("/")).contains("..");
    }

    /**
     * Folders of the stack components a set of files declares in its composition document. Only a root that is
     * exactly {@code components/<id>} of a component with a stack qualifies, which is the folder the stack template
     * is scaffolded to; an undeclared folder, an unreadable document or a different root contributes none.
     * @param files the draft files, the document among them
     * @return roots such as {@code components/api}, empty when there is no readable document
     */
    private static List<String> declaredComponentRoots(List<WorkspaceFile> files) {
        CompositionDocument composition = compositionOf(files);
        return (composition == null || composition.components() == null ? List.<CompositionDocument.Component>of()
                : composition.components()).stream()
                .filter(component -> component.stackId() != null && component.id() != null
                        && (COMPONENTS_ROOT + component.id()).equals(component.root()))
                .map(CompositionDocument.Component::root)
                .toList();
    }

    /**
     * Tests roots of the components an evaluation selects, {@code tests/components/<id>/}: the Sandbox grades each one
     * against its own root as soon as the evaluation names a source root for every selected component, whatever the
     * public root of the component is (a console backend stays at the repository root).
     * @param files the draft files that may hold the evaluation
     * @param more more draft files that may hold it
     * @return the roots, empty without a readable evaluation that selects components
     */
    private static java.util.stream.Stream<String> evaluatedTestRoots(List<WorkspaceFile> files,
            List<WorkspaceFile> more) {
        List<WorkspaceFile> all = new ArrayList<>(files);
        all.addAll(more);
        EvaluationDocument evaluation = evaluationOf(all);
        if (evaluation == null || evaluation.selectedComponents() == null) {
            return java.util.stream.Stream.empty();
        }
        return evaluation.selectedComponents().stream().filter(java.util.Objects::nonNull)
                .map(id -> EvaluationDocument.HIDDEN_ROOT + id + "/");
    }

    /**
     * Tests roots of the selected JavaScript and TypeScript frontends, whose hidden tests the runner reports by file.
     * @param files every file of the draft
     * @return the roots, such as {@code tests/components/web/}
     */
    private static List<String> evaluatedFrontendTestRoots(List<WorkspaceFile> files) {
        return selectedComponents(files).stream()
                .filter(component -> component.function() == ExecutionFunction.FRONTEND
                        && VITEST_FRONTENDS.contains(component.technologyId()))
                .map(component -> EvaluationDocument.HIDDEN_ROOT + component.id() + "/")
                .toList();
    }

    /**
     * Pseudo roots of the selected backends, {@code components/<id>}, so the layout of the language reads their hidden
     * tests under {@code tests/components/<id>/}. A console backend at the repository root is graded from there too.
     * @param files every file of the draft
     * @return the pseudo roots
     */
    private static List<String> evaluatedBackendRoots(List<WorkspaceFile> files) {
        return selectedComponents(files).stream()
                .filter(component -> component.function() == ExecutionFunction.BACKEND)
                .map(component -> COMPONENTS_ROOT + component.id())
                .toList();
    }

    // The components of the composition that the evaluation selects; empty when either document is missing or unread.
    private static List<CompositionDocument.Component> selectedComponents(List<WorkspaceFile> files) {
        CompositionDocument composition = compositionOf(files);
        EvaluationDocument evaluation = evaluationOf(files);
        if (composition == null || composition.components() == null || evaluation == null
                || evaluation.selectedComponents() == null) {
            return List.of();
        }
        return composition.components().stream()
                .filter(component -> component != null && component.id() != null
                        && evaluation.selectedComponents().contains(component.id()))
                .toList();
    }

    // The evaluation the draft declares, null when it has none or it cannot be read.
    private static EvaluationDocument evaluationOf(List<WorkspaceFile> files) {
        return files.stream().filter(file -> EvaluationDocument.PATH.equals(normalize(file.path()))
                        && file.content() != null)
                .findFirst().map(file -> {
                    try {
                        return CompositionParser.parseEvaluation(file.content().getBytes(StandardCharsets.UTF_8))
                                .document();
                    } catch (InvalidCompositionException invalid) {
                        return null;
                    }
                }).orElse(null);
    }

    // The composition the draft declares, null when it has none or it cannot be read.
    private static CompositionDocument compositionOf(List<WorkspaceFile> files) {
        return files.stream().filter(file -> CompositionDocument.PATH.equals(file.path()) && file.content() != null)
                .findFirst().map(file -> {
                    try {
                        return CompositionParser.parsePublic(file.content().getBytes(StandardCharsets.UTF_8))
                                .document();
                    } catch (InvalidCompositionException invalid) {
                        return null;
                    }
                }).orElse(null);
    }

    /**
     * Whether a test case belongs to a private test class.
     * @param caseId runner case identifier, {@code Class#method}
     * @param privateClasses names of the private suites as the runner reports them: fully qualified class names for
     *        a mirrored layout (Java), test file paths for a separate one (TypeScript, {@code hidden/index.test.ts})
     * @return true for a private test
     */
    public static boolean isPrivateCase(String caseId, List<String> privateClasses) {
        int hash = caseId.indexOf('#');
        String type = hash < 0 ? caseId : caseId.substring(0, hash);
        int nested = type.indexOf('$');
        String outer = nested < 0 ? type : type.substring(0, nested);
        return privateClasses.stream().anyMatch(name -> name.equals(outer)
                || outer.indexOf('.') < 0 && name.endsWith("." + outer));
    }

    /**
     * Digest of a file set: SHA-256 over the files sorted by path, each as
     * {@code path NUL content NUL} in UTF-8, with {@code \} read as {@code /}.
     * @param files the files
     * @return lower-case hexadecimal digest
     */
    public static String digestOf(List<WorkspaceFile> files) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            files.stream().map(file -> new WorkspaceFile(normalize(file.path()), file.content()))
                    .sorted(Comparator.comparing(WorkspaceFile::path))
                    .forEach(file -> {
                        digest.update(file.path().getBytes(StandardCharsets.UTF_8));
                        digest.update((byte) 0);
                        digest.update(file.content().getBytes(StandardCharsets.UTF_8));
                        digest.update((byte) 0);
                    });
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is not available", unavailable);
        }
    }

    private static String normalize(String path) {
        return path.replace('\\', '/');
    }
}
