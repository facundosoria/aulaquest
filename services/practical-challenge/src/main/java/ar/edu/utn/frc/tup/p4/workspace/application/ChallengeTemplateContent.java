package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentVisibleTests;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CompositeProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Layout of the authoring content of a practical challenge and the rule that
 * decides when it is complete. The paths live here, in one place, so the
 * authoring flows and the evaluator agree on where every piece of the content
 * is. Every path hangs from the editor root, which is the subtree the creator
 * authors and the editor projects.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
final class ChallengeTemplateContent {

    /**
     * Statement file, relative to the editor root. It is the source of truth
     * of the statement; the challenge row keeps a denormalized copy.
     */
    static final String STATEMENT_FILE = "consigna.md";

    /**
     * Source file the student starts from, relative to the editor root. It is
     * read from the Java project layout, so the constant and the layout that a
     * language declares cannot drift apart.
     */
    static final String MAIN_SOURCE_FILE = JavaProjectLayout.INSTANCE.mainSource();

    /** Project descriptor required on the student branch. */
    static final String POM_FILE = JavaProjectLayout.INSTANCE.projectDescriptor();

    /** Project readme required on the student branch. */
    static final String README_FILE = JavaProjectLayout.INSTANCE.readme();

    /**
     * Tests tree, relative to the repository root. Its separate branch contains
     * the private evaluation sources.
     */
    static final String TESTS_DIRECTORY = "tests";

    /**
     * Public Java test sources, optional within the student project.
     */
    static final String PUBLIC_CASES_DIRECTORY = JavaProjectLayout.INSTANCE.visibleTestsDirectory();

    /**
     * Tests branch wrapper overlaid by Sandbox onto the student project root.
     */
    static final String RESERVED_CASES_DIRECTORY = TESTS_DIRECTORY;

    /** Grading configuration filename required by the confirmed Sandbox wrapper. */
    static final String GRADING_FILE = RESERVED_CASES_DIRECTORY + "/grading.yml";

    /** The stacks a component of a composition can be written in. */
    private static final List<ProjectLayout> COMPONENT_LAYOUTS = List.of(JavaProjectLayout.INSTANCE,
            ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout.INSTANCE,
            ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout.INSTANCE,
            ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout.INSTANCE,
            ar.edu.utn.frc.tup.p4.engine.toolchain.AngularProjectLayout.INSTANCE,
            ar.edu.utn.frc.tup.p4.engine.toolchain.FrontendJavaScriptProjectLayout.INSTANCE,
            ar.edu.utn.frc.tup.p4.engine.toolchain.FrontendTypeScriptProjectLayout.INSTANCE);

    /** Hidden JUnit source directory within the Sandbox tests wrapper. */
    static final String HIDDEN_JAVA_TESTS_DIRECTORY = JavaProjectLayout.INSTANCE.hiddenTestsRoot();

    /**
     * Path segments that never carry a public production source, whatever the
     * language root they sit under. Reference sources reveal the answer just
     * like tests do.
     */
    private static final Set<String> NON_PRODUCTION_SEGMENTS = Set.of("test", "tests", "reference", "references");

    /**
     * Whether an editor path belongs to the separate tests branch. The canonical
     * editor API stores grading config below the wrapper and maps that wrapper
     * to the tests branch root; source tests outside it are ordinary main files.
     * @param editorRoot the editor root
     * @param filePath the repository path
     * @return true when the path belongs to tests
     */
    static boolean isTestsContent(String editorRoot, String filePath) {
        if (filePath == null) {
            return false;
        }
        String normalized = filePath.replace('\\', '/');
        String root = editorRoot == null || editorRoot.isBlank() ? "" : editorRoot + "/";
        String testsRoot = root + TESTS_DIRECTORY + "/";
        return normalized.startsWith(testsRoot);
    }

    static String toTestsBranchPath(String editorRoot, String filePath) {
        String normalized = filePath.replace('\\', '/');
        String root = editorRoot == null || editorRoot.isBlank() ? "" : editorRoot + "/";
        String testsRoot = root + TESTS_DIRECTORY + "/";
        return normalized.startsWith(testsRoot) ? normalized.substring(root.length()) : normalized;
    }

    static String toEditorPath(String editorRoot, String branchPath) {
        String normalized = branchPath.replace('\\', '/');
        if (normalized.startsWith("tests/")) {
            return path(editorRoot, normalized);
        }
        if (normalized.startsWith("src/test/java/ar/edu/utn/hidden/")) {
            return path(editorRoot, TESTS_DIRECTORY + "/" + normalized);
        }
        return path(editorRoot, TESTS_DIRECTORY + "/" + normalized);
    }

    static boolean isTestsBranchPath(String branchPath) {
        return branchPath != null && ("grading.yml".equals(branchPath)
                || branchPath.startsWith("tests/")
                || branchPath.startsWith("src/test/java/ar/edu/utn/hidden/"));
    }

    private ChallengeTemplateContent() {
    }

    /**
     * Lists missing student-project and Sandbox wrapper files. Public tests are
     * optional; grading configuration and a hidden test source are required.
     * @param editorRoot the editor root of the repository, relative to the root
     * @param files the files the template currently has
     * @return the missing pieces, empty when the content is complete
     */
    static List<String> missing(String editorRoot, List<WorkspaceFile> files) {
        return missing(editorRoot, files, files, JavaProjectLayout.INSTANCE);
    }

    /**
     * Missing pieces by type; inline types follow {@link InlineTemplateContent}.
     * @param editorRoot the configured editor root
     * @param mainFiles the main branch files
     * @param hiddenFiles the hidden branch files
     * @param type the challenge type, null for the workspace rules
     * @return the missing pieces, empty when complete
     */
    static List<String> missing(String editorRoot, List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles,
            ChallengeType type) {
        return missing(editorRoot, mainFiles, hiddenFiles, type, JavaProjectLayout.INSTANCE);
    }

    /**
     * Missing pieces by type and by the slots of the language. A piece is named
     * after the role it plays, so a professor is told what his language really
     * needs instead of a path of another one.
     * @param editorRoot the configured editor root
     * @param mainFiles the main branch files
     * @param hiddenFiles the hidden branch files
     * @param type the challenge type, null for the workspace rules
     * @param layout the slots the challenge language requires
     * @return the missing pieces, empty when complete
     */
    static List<String> missing(String editorRoot, List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles,
            ChallengeType type, ProjectLayout layout) {
        if (type != null && type.isInline()) {
            return InlineTemplateContent.missing(editorRoot, mainFiles, hiddenFiles, type, layout);
        }
        if (type == ChallengeType.REFACTORING) {
            return RefactoringTemplateContent.missing(editorRoot, mainFiles, hiddenFiles, layout);
        }
        List<String> missing = missing(editorRoot, mainFiles, hiddenFiles, layout);
        if (type == ChallengeType.BUG_FIXING) {
            return withVisibleTest(editorRoot, mainFiles, layout, missing);
        }
        return missing;
    }

    /**
     * A bug-fixing challenge needs at least one public test: it is what shows the student the failing behavior.
     * Without one the student's build runs no test at all and any edit passes, so the save is rejected instead.
     * @param editorRoot the editor root of the repository
     * @param mainFiles the main branch files
     * @param layout the slots of the challenge language
     * @param missing the pieces already missing
     * @return the missing pieces, plus the public tests folder when it holds no test source
     */
    private static List<String> withVisibleTest(String editorRoot, List<WorkspaceFile> mainFiles,
            ProjectLayout layout, List<String> missing) {
        String publicRoot = path(editorRoot, layout.publicTestsRoot());
        boolean hasVisibleTest = mainFiles.stream()
                .anyMatch(file -> isTestSourceUnder(file, publicRoot, layout) && isPresent(file.content()));
        if (hasVisibleTest) {
            return missing;
        }
        List<String> withTest = new ArrayList<>(missing);
        withTest.add(path(editorRoot, layout.visibleTestsDirectory()) + "/");
        return List.copyOf(withTest);
    }

    /**
     * Lists the required Java and frontend pieces of a composed challenge.
     * @param editorRoot configured editor root
     * @param mainFiles main branch files
     * @param hiddenFiles hidden branch files
     * @param type challenge type
     * @param backend Java layout
     * @param frontendKind selected frontend
     * @return missing paths
     */
    static List<String> missing(String editorRoot, List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles,
            ChallengeType type, ProjectLayout backend, FrontendKind frontendKind) {
        return missing(editorRoot, editorRoot, mainFiles, hiddenFiles, type, backend, frontendKind);
    }

    /**
     * Lists the required pieces of a challenge whose backend project may sit below the editor root, as the backend
     * of a web stack does. Only the backend slots move: a frontend stays under the editor root and the private
     * pieces stay on the tests branch.
     * @param editorRoot configured editor root
     * @param backendRoot folder of the backend project, the editor root when the project is not nested
     * @param mainFiles main branch files
     * @param hiddenFiles hidden branch files
     * @param type challenge type
     * @param backend backend layout
     * @param frontendKind selected frontend
     * @return missing paths
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    static List<String> missing(String editorRoot, String backendRoot, List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> hiddenFiles, ChallengeType type, ProjectLayout backend, FrontendKind frontendKind) {
        if (frontendKind == null || frontendKind == FrontendKind.NONE) {
            return missing(backendRoot, mainFiles, hiddenFiles, type, backend);
        }
        if (type != null && type.isInline()) {
            return InlineTemplateContent.missing(editorRoot, mainFiles, hiddenFiles, type, backend);
        }
        CompositeProjectLayout composed = CompositeProjectLayout.forKind(backend, frontendKind);
        List<String> backendMissing = missing(backendRoot, mainFiles, hiddenFiles, composed.backend());
        // The bug-fixing rule of a visible test applies to the backend project with or without a frontend; a test of
        // the frontend does not satisfy it, because the backend is the project whose tests run.
        List<String> missing = new ArrayList<>(type == ChallengeType.BUG_FIXING
                ? withVisibleTest(backendRoot, mainFiles, composed.backend(), backendMissing) : backendMissing);
        missing.addAll(missingFrontend(editorRoot, mainFiles, composed));
        return List.copyOf(missing);
    }

    static List<String> missing(String editorRoot, List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles) {
        return missing(editorRoot, mainFiles, hiddenFiles, JavaProjectLayout.INSTANCE);
    }

    /**
     * Missing pieces of a project, resolved against the slots of its language.
     * @param editorRoot the editor root of the repository
     * @param mainFiles the main branch files
     * @param hiddenFiles the hidden branch files
     * @param layout the slots of the challenge language
     * @return the missing pieces, empty when complete
     */
    static List<String> missing(String editorRoot, List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles,
            ProjectLayout layout) {
        String legacyRoot = legacyEditorRoot(editorRoot, mainFiles);
        boolean hasProductionSource = hasProductionSource(editorRoot, mainFiles, layout);
        if (!hasProductionSource && layout.legacyStarterLayout() && mainFiles.stream().anyMatch(file -> file.path() != null
                && (path(legacyRoot, STATEMENT_FILE).equals(file.path())
                || file.path().startsWith(path(legacyRoot, "starter/"))
                || !legacyRoot.isBlank() && file.path().startsWith(legacyRoot + "/")
                && !file.path().startsWith(legacyRoot + "/src/main/java/")))) {
            return legacyMissing(legacyRoot, mainFiles);
        }
        String requiredSourcePath = productionSourcePath(editorRoot, layout);
        String descriptorPath = path(editorRoot, layout.projectDescriptor());
        String readmePath = path(editorRoot, layout.readme());
        String gradingPath = GRADING_FILE;
        String hiddenTestsPath = layout.hiddenTestsRoot();
        String relativeHiddenTests = relativeHiddenTestsRoot(layout);
        List<String> missing = new ArrayList<>();
        if (!hasProductionSource) {
            missing.add(requiredSourcePath);
        }
        if (!hasContent(mainFiles, descriptorPath)) {
            missing.add(descriptorPath);
        }
        if (!hasContent(mainFiles, readmePath)) {
            missing.add(readmePath);
        }
        missing.addAll(missingAdditionalFiles(editorRoot, mainFiles, layout));
        missing.addAll(missingPrivateProject(editorRoot, mainFiles, hiddenFiles, layout));
        if (layout.gradingFileRequired() && !hasContent(hiddenFiles, gradingPath)
                && !hasContent(hiddenFiles, "grading.yml")
                && !hasContent(mainFiles, path(editorRoot, gradingPath))) {
            missing.add(gradingPath);
        }
        if (hiddenFiles.stream().noneMatch(file -> isTestSourceUnder(file, hiddenTestsPath, layout)
                || isTestSourceUnder(file, relativeHiddenTests, layout))
                && mainFiles.stream().noneMatch(file -> isTestSourceUnder(file,
                        path(editorRoot, relativeHiddenTests), layout))
                && !hasSelectedComponentHiddenTest(hiddenFiles)) {
            missing.add(hiddenTestsPath + "/");
        }
        return List.copyOf(missing);
    }

    /**
     * The additional files of the layout that the project lacks, by path.
     * @param editorRoot the editor root of the repository
     * @param mainFiles the main branch files
     * @param layout the slots of the challenge language
     * @return the absent files, empty for a layout that lists none
     */
    private static List<String> missingAdditionalFiles(String editorRoot, List<WorkspaceFile> mainFiles,
            ProjectLayout layout) {
        return layout.additionalRequiredFiles().stream().map(required -> path(editorRoot, required))
                .filter(required -> !hasContent(mainFiles, required)).toList();
    }

    private static List<String> missingPrivateProject(String editorRoot, List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> hiddenFiles, ProjectLayout layout) {
        if (!layout.equals(ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout.INSTANCE)) {
            return List.of();
        }
        return List.of("tests/hidden/HiddenTests.csproj", "tests/hidden/packages.lock.json").stream()
                .filter(required -> !hasContent(hiddenFiles, required)
                        && !hasContent(mainFiles, path(editorRoot, required))
                        && !hasComponentPrivateProject(hiddenFiles, required)).toList();
    }

    /**
     * Tells whether a selected component of a composition holds the private project file in its own folder, the
     * place the Sandbox reads it from when it grades the component: {@code tests/components/<id>/hidden/<file>}
     * instead of {@code tests/hidden/<file>}.
     * @param hiddenFiles the hidden branch files
     * @param required the classic path of the project file
     * @return true when a selected component carries the file
     */
    private static boolean hasComponentPrivateProject(List<WorkspaceFile> hiddenFiles, String required) {
        String name = required.substring(required.lastIndexOf('/') + 1);
        return SuiteToComponentDerivation.selectedComponents(hiddenFiles).stream()
                .map(component -> EvaluationDocument.HIDDEN_ROOT + component + "/hidden/" + name)
                .anyMatch(path -> hasContent(hiddenFiles, path));
    }

    /**
     * Hidden tests root as an older template may have authored it, without the
     * tests branch prefix.
     * @param layout the slots of the language
     * @return the root relative to the project
     */
    private static String relativeHiddenTestsRoot(ProjectLayout layout) {
        String root = layout.hiddenTestsRoot();
        String prefix = TESTS_DIRECTORY + "/";
        return root.startsWith(prefix) ? root.substring(prefix.length()) : root;
    }

    private static List<String> legacyMissing(String editorRoot, List<WorkspaceFile> files) {
        List<String> missing = new ArrayList<>();
        if (!hasContent(files, path(editorRoot, STATEMENT_FILE))) {
            missing.add(path(editorRoot, STATEMENT_FILE));
        }
        if (!files.stream().anyMatch(file -> file.path() != null
                && file.path().startsWith(path(editorRoot, "starter/")))) {
            missing.add(path(editorRoot, "starter/"));
        }
        if (files.stream().noneMatch(file -> isTestSourceUnder(file, path(editorRoot, TESTS_DIRECTORY + "/public")))) {
            missing.add(path(editorRoot, TESTS_DIRECTORY + "/public/"));
        }
        return List.copyOf(missing);
    }

    private static boolean hasContent(List<WorkspaceFile> files, String path) {
        return files.stream().anyMatch(file -> path.equals(file.path()) && isPresent(file.content()));
    }

    private static boolean hasProductionSource(String editorRoot, List<WorkspaceFile> files, ProjectLayout layout) {
        String root = layout.productionSourceRoot();
        if (root == null || root.isBlank()) {
            return hasContent(files, path(editorRoot, layout.mainSource()));
        }
        String sourceRoot = path(editorRoot, root) + "/";
        return files.stream().anyMatch(file -> isProductionSource(file, sourceRoot, layout));
    }

    private static boolean isProductionSource(WorkspaceFile file, String sourceRoot, ProjectLayout layout) {
        String filePath = file.path();
        if (filePath == null || !filePath.startsWith(sourceRoot) || !isPresent(file.content())
                || !layout.isSourceFile(filePath) || layout.isTestSourceName(filePath)) {
            return false;
        }
        String relative = filePath.substring(sourceRoot.length());
        return Arrays.stream(relative.split("/"))
                .noneMatch(segment -> NON_PRODUCTION_SEGMENTS.contains(segment.toLowerCase(Locale.ROOT)));
    }

    private static String productionSourcePath(String editorRoot, ProjectLayout layout) {
        String root = layout.productionSourceRoot();
        return root == null || root.isBlank() ? path(editorRoot, layout.mainSource()) : path(editorRoot, root) + "/";
    }

    /**
     * The hidden tests of a composition live under the folder of each component, whatever the layout of the challenge,
     * and their names are free: a suite selects them by class. A challenge without a selection has no such folders.
     * @param hiddenFiles the files of the tests branch
     * @return true when a selected component has a hidden source of any known stack
     */
    private static boolean hasSelectedComponentHiddenTest(List<WorkspaceFile> hiddenFiles) {
        return SuiteToComponentDerivation.selectedComponents(hiddenFiles).stream()
                .map(component -> EvaluationDocument.HIDDEN_ROOT + component + "/")
                .anyMatch(folder -> hiddenFiles.stream().anyMatch(file -> file.path() != null
                        && file.path().startsWith(folder)
                        && COMPONENT_LAYOUTS.stream().anyMatch(layout -> layout.isSourceFile(file.path()))));
    }

    private static boolean isTestSourceUnder(WorkspaceFile file, String directory) {
        return isTestSourceUnder(file, directory, JavaProjectLayout.INSTANCE);
    }

    private static boolean isTestSourceUnder(WorkspaceFile file, String directory, ProjectLayout layout) {
        return file.path() != null
                && file.path().startsWith(directory + "/")
                && layout.isTestSourceName(file.path());
    }

    /**
     * Lists the test sources written outside the tests tree. They reveal the
     * expected behavior, so only the tests tree may carry them.
     * @param editorRoot the editor root of the repository
     * @param files the files the commit would write
     * @return the offending paths, empty when there are none
     */
    static List<String> misplacedTestSources(String editorRoot, List<WorkspaceFile> files) {
        return misplacedTestSources(editorRoot, files, JavaProjectLayout.INSTANCE);
    }

    /**
     * Lists the test sources written outside the public test root and the
     * tests tree of a language. The public root accepts a test in any package
     * under it, even when the visible scaffold sits in a narrower directory.
     * A file under the bare private root is always rejected, while the tests
     * branch wrapper stays allowed.
     * @param editorRoot the editor root of the repository
     * @param files the files the commit would write
     * @param layout the slots of the challenge language
     * @return the offending paths, empty when there are none
     */
    static List<String> misplacedTestSources(String editorRoot, List<WorkspaceFile> files, ProjectLayout layout) {
        return misplacedTestSources(editorRoot, editorRoot, files, layout);
    }

    /**
     * Lists the misplaced test sources of a project that may sit below the editor root. The public roots follow the
     * project; the tests branch wrapper stays at the editor root, so a test copied to a {@code tests} folder inside
     * the project is rejected instead of reaching the public branch.
     * @param editorRoot the editor root of the repository
     * @param backendRoot the folder of the project, the editor root when it is not nested
     * @param files the files the commit would write
     * @param layout the slots of the challenge language
     * @return the offending paths, empty when there are none; the hidden tests of a composed component under
     *         {@code tests/components/} are private by construction and never offending
     */
    private static List<String> misplacedTestSources(String editorRoot, String backendRoot,
            List<WorkspaceFile> files, ProjectLayout layout) {
        String legacyRoot = legacyEditorRoot(editorRoot, files);
        String relativePublicRoot = layout.publicTestsRoot();
        int lastSlash = relativePublicRoot.lastIndexOf('/');
        String sourceTestsRoot = lastSlash < 0 ? null : path(backendRoot, relativePublicRoot.substring(0, lastSlash));
        String publicTestsRoot = path(backendRoot, relativePublicRoot);
        String hiddenTestsRoot = path(backendRoot, relativeHiddenTestsRoot(layout));
        String branchHiddenTestsRoot = path(editorRoot, layout.hiddenTestsRoot());
        return files.stream()
                .map(WorkspaceFile::path)
                .filter(layout::isSourceFile)
                .filter(path -> !isComponentHiddenTest(editorRoot, path))
                .filter(path -> isMisplacedTestSource(path, layout, sourceTestsRoot, publicTestsRoot,
                        hiddenTestsRoot, branchHiddenTestsRoot, legacyRoot))
                .toList();
    }

    private static boolean isComponentHiddenTest(String editorRoot, String path) {
        return path != null && path.startsWith(path(editorRoot, EvaluationDocument.HIDDEN_ROOT));
    }

    private static boolean isMisplacedTestSource(String path, ProjectLayout layout, String sourceTestsRoot,
            String publicTestsRoot, String hiddenTestsRoot, String branchHiddenTestsRoot, String legacyRoot) {
        if (path.startsWith(branchHiddenTestsRoot + "/")
                || path.startsWith(path(legacyRoot, TESTS_DIRECTORY + "/private") + "/")
                || path.startsWith(path(legacyRoot, TESTS_DIRECTORY + "/public") + "/")) {
            return false;
        }
        if (path.startsWith(publicTestsRoot + "/")) {
            return path.startsWith(hiddenTestsRoot + "/");
        }
        return sourceTestsRoot != null && path.startsWith(sourceTestsRoot + "/") || layout.isTestSourceName(path);
    }

    /**
     * Rejects misplaced tests for the selected Java frontend composition. Hidden tests of a composed component under
     * {@code tests/components/} are private by construction and never offending.
     * @param editorRoot configured editor root
     * @param files main branch files
     * @param backend Java layout
     * @param frontendKind selected frontend
     * @return offending paths
     */
    static List<String> misplacedTestSources(String editorRoot, List<WorkspaceFile> files,
            ProjectLayout backend, FrontendKind frontendKind) {
        return misplacedTestSources(editorRoot, editorRoot, files, backend, frontendKind);
    }

    /**
     * Rejects misplaced tests of a challenge whose backend project may sit below the editor root. Hidden tests of a
     * composed component under {@code tests/components/} are private by construction and never offending.
     * @param editorRoot configured editor root
     * @param backendRoot folder of the backend project, the editor root when it is not nested
     * @param files main branch files
     * @param backend backend layout
     * @param frontendKind selected frontend
     * @return offending paths
     */
    static List<String> misplacedTestSources(String editorRoot, String backendRoot, List<WorkspaceFile> files,
            ProjectLayout backend, FrontendKind frontendKind) {
        if (frontendKind == null || frontendKind == FrontendKind.NONE) {
            return misplacedTestSources(editorRoot, backendRoot, files, backend);
        }
        return misplacedTestSources(editorRoot, backendRoot, files,
                CompositeProjectLayout.forKind(backend, frontendKind));
    }

    /**
     * Rejects misplaced tests of a challenge with a composition. The visible tests of any component, not only the
     * backend that owns the editor layout, are admitted under the public test root of that component's language;
     * its hidden tests stay in the tests branch and a hidden class inside the public root is still refused.
     * @param editorRoot configured editor root
     * @param backendRoot folder of the backend project, the editor root when it is not nested
     * @param files main branch files
     * @param backend backend layout
     * @param frontendKind selected frontend
     * @param componentRoots repository folders of the components of the composition
     * @return offending paths
     */
    static List<String> misplacedTestSources(String editorRoot, String backendRoot, List<WorkspaceFile> files,
            ProjectLayout backend, FrontendKind frontendKind, List<String> componentRoots) {
        return misplacedTestSources(editorRoot, backendRoot, files, backend, frontendKind, componentRoots, null);
    }

    /**
     * Rejects misplaced tests of a challenge with a composition. A test is admitted when the visible folder of a
     * component of the composition of the resulting tree holds it (see {@link ComponentVisibleTests}), the layout of
     * the technology of that component deciding what a test is. The {@code componentRoots} are the folders of
     * components a save scaffolds without declaring them, admitted by any known stack as before.
     * @param editorRoot configured editor root
     * @param backendRoot folder of the backend project, the editor root when it is not nested
     * @param files main branch files
     * @param backend backend layout
     * @param frontendKind selected frontend
     * @param componentRoots folders of components the composition does not declare
     * @param composition the composition of the resulting tree, null when it has none
     * @return offending paths
     */
    static List<String> misplacedTestSources(String editorRoot, String backendRoot, List<WorkspaceFile> files,
            ProjectLayout backend, FrontendKind frontendKind, List<String> componentRoots,
            CompositionDocument composition) {
        List<String> misplaced = misplacedTestSources(editorRoot, backendRoot, files, backend, frontendKind);
        List<String> undeclared = componentRoots == null ? List.of() : componentRoots;
        return misplaced.stream().filter(offending -> !isComponentVisibleTest(editorRoot, undeclared, offending)
                && !ComponentVisibleTests.admits(composition, editorRoot, offending)).toList();
    }

    /**
     * Whether a test source sits where the layout of one of the languages of a component accepts a public test,
     * counted from the folder of that component.
     * @param editorRoot configured editor root
     * @param componentRoots folders of the components
     * @param filePath the test source
     * @return true when a component admits the file as a visible test
     */
    private static boolean isComponentVisibleTest(String editorRoot, List<String> componentRoots, String filePath) {
        List<WorkspaceFile> single = List.of(new WorkspaceFile(filePath, ""));
        return componentRoots.stream().filter(root -> filePath.startsWith(root + "/"))
                .anyMatch(root -> COMPONENT_LAYOUTS.stream().filter(layout -> layout.isSourceFile(filePath))
                        .anyMatch(layout -> misplacedTestSources(editorRoot, root, single, layout).isEmpty()));
    }

    /**
     * Rejects misplaced tests in both projects of a composed challenge. Hidden tests of a composed component under
     * {@code tests/components/} are private by construction and never offending.
     * @param editorRoot configured editor root
     * @param files main branch files
     * @param layout composed layout
     * @return offending paths
     */
    static List<String> misplacedTestSources(String editorRoot, List<WorkspaceFile> files,
            CompositeProjectLayout layout) {
        return misplacedTestSources(editorRoot, editorRoot, files, layout);
    }

    private static List<String> misplacedTestSources(String editorRoot, String backendRoot,
            List<WorkspaceFile> files, CompositeProjectLayout layout) {
        List<String> misplaced = new ArrayList<>(misplacedTestSources(editorRoot, backendRoot, files,
                layout.backend()));
        String frontendRoot = path(editorRoot, layout.frontendPrefix());
        String publicRoot = path(frontendRoot, layout.frontend().visibleTestsDirectory());
        misplaced.addAll(files.stream().map(WorkspaceFile::path)
                .filter(layout.frontend()::isSourceFile)
                .filter(filePath -> !isComponentHiddenTest(editorRoot, filePath))
                .filter(filePath -> layout.frontend().isTestSourceName(filePath)
                        && !filePath.startsWith(publicRoot + "/"))
                .toList());
        return List.copyOf(misplaced);
    }

    /**
     * The visible test directories the selected challenge accepts, so a rejection can
     * name the folder the professor should use instead of a folder the layout does not
     * read. A challenge with a frontend also accepts the frontend's visible directory.
     * @param editorRoot the editor root of the repository
     * @param backend the layout of the backend project
     * @param frontendKind the frontend the challenge declares, or null for none
     * @return the visible test directories, backend first
     */
    static List<String> visibleTestDirectories(String editorRoot, ProjectLayout backend, FrontendKind frontendKind) {
        List<String> directories = new ArrayList<>();
        directories.add(path(editorRoot, backend.visibleTestsDirectory()));
        if (frontendKind != null && frontendKind != FrontendKind.NONE) {
            ProjectLayout frontend = CompositeProjectLayout.forKind(backend, frontendKind).frontend();
            directories.add(path(path(editorRoot, CompositeProjectLayout.FRONTEND_PREFIX),
                    frontend.visibleTestsDirectory()));
        }
        return List.copyOf(directories);
    }

    private static List<String> missingFrontend(String editorRoot, List<WorkspaceFile> mainFiles,
            CompositeProjectLayout composed) {
        ProjectLayout layout = composed.frontend();
        String frontendRoot = path(editorRoot, composed.frontendPrefix());
        List<String> required = new ArrayList<>();
        required.add(path(frontendRoot, layout.mainSource()));
        required.add(path(frontendRoot, layout.projectDescriptor()));
        required.add(path(frontendRoot, layout.readme()));
        required.addAll(layout.additionalRequiredFiles().stream()
                .map(file -> path(frontendRoot, file)).toList());
        return required.stream().filter(requiredPath -> !hasContent(mainFiles, requiredPath)).toList();
    }

    static String legacyEditorRoot(String editorRoot, List<WorkspaceFile> files) {
        if (editorRoot != null && !editorRoot.isBlank()) {
            return editorRoot;
        }
        return files.stream().map(WorkspaceFile::path).filter(path -> path != null)
                .anyMatch(path -> path.startsWith("template/consigna.md") || path.startsWith("template/starter/"))
                ? "template" : "";
    }

    /**
     * Builds the repository path of a piece of the content.
     * @param editorRoot the editor root of the repository
     * @param relative the piece, relative to the editor root
     * @return the repository relative path
     */
    static String path(String editorRoot, String relative) {
        return editorRoot == null || editorRoot.isBlank() ? relative : editorRoot + "/" + relative;
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}
