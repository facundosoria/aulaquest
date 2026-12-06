package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.EvaluationDocumentWriter;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Lays out a Java bug-fixing challenge with a JavaScript or TypeScript frontend so that both projects are graded, and
 * the bug can be planted in either of them. It runs after {@link ChallengeTypeTemplateSeeder} planted the default
 * Java bug, on the files of the composite template: the Java project moves out of the repository root to
 * {@code components/api}, because a composition that gives the frontend a stack is version 2 and a version 2
 * composition cannot keep a component in the root, and the frontend stays in {@code frontend/}, where the template
 * ships it.
 *
 * <p>Per-component grading needs three things the composite template does not have: the public composition, where the
 * frontend carries its frontend stack and a TEST task; the private evaluation, which selects both components with
 * their source roots; and the hidden tests of each component under its own {@code tests/components/<id>/}, which is
 * where the Sandbox looks for them once the evaluation names source roots. The grading file gets one suite per
 * component and the {@code suite_to_component} map the folders give.
 *
 * <p>The seed is idempotent: a template that already has a composition is left as it is.
 */
@SuppressWarnings("PMD.CommentSize")
final class GradedFrontendBugFixSeed {

    /** Id of the Java backend component. */
    static final String BACKEND_ID = "api";

    /** Id of the frontend component. */
    static final String FRONTEND_ID = "web";

    /** Root of the Java backend component, where the project moves to. */
    static final String BACKEND_ROOT = StackTemplateLayout.BACKEND_ROOT;

    /** Root folder that stays where it is: the frontend and the private and platform folders. */
    private static final List<String> STAYS = List.of("frontend/", "tests/", ".tpi/", ".github/",
            BACKEND_ROOT + "/");

    /** Hidden Java tests of the composite template, before the move. */
    private static final String LEGACY_JAVA_HIDDEN = "tests/src/test/java/";

    /** Hidden Java tests of the backend component, after the move. */
    private static final String BACKEND_HIDDEN = EvaluationDocument.HIDDEN_ROOT + BACKEND_ID + "/src/test/java/";

    /** Folder of the hidden Vitest files of the frontend component, relative to its tests root. */
    private static final String FRONTEND_HIDDEN = "tests/hidden/";

    /** Grading file on the tests branch. */
    private static final String GRADING_FILE = SuiteToComponentDerivation.GRADING_PATH;

    /** Line that opens the list of suites in a grading file. */
    private static final String SUITES_LINE = "suites:";

    /** Author of the platform commits, as the other provisioning seeds name it. */
    private static final String AUTHOR = "Platform";

    /** Points of the frontend suite when it is the only one. */
    private static final int ALL_POINTS = 100;

    /** Points of the frontend suite when the backend has suites too. */
    private static final int HALF_POINTS = 50;

    /** E-mail of the platform commits. */
    private static final String EMAIL = "platform@localhost";

    private GradedFrontendBugFixSeed() {
    }

    /**
     * Tells whether a frontend can be graded next to a Java bug-fixing backend: only frontends a runner grades with
     * Vitest have a frontend stack. Angular has none, so its bug can only be in the Java project.
     * @param kind the frontend of the challenge
     * @return true for a JavaScript or a TypeScript frontend
     */
    static boolean grades(FrontendKind kind) {
        return kind == FrontendKind.JAVASCRIPT || kind == FrontendKind.TYPESCRIPT;
    }

    /**
     * Creates the commits that make both components graded.
     * @param kind the frontend of the challenge, JavaScript or TypeScript
     * @param mainFiles the files of the main branch
     * @param testsFiles the files of the tests branch, with the {@code tests/} prefix
     * @return the commits still to write: both for a template without a composition, the tests one alone when the
     *         composition of this seed is already on main and the tests branch has no evaluation, none when both are
     *         there, the template has a composition of its own or the frontend is not graded
     */
    static List<CommitCommand> commands(FrontendKind kind, List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> testsFiles) {
        if (!grades(kind)) {
            return List.of();
        }
        String technology = kind.name().toLowerCase(Locale.ROOT);
        String composition = composition(technology);
        String current = contentAt(mainFiles, CompositionDocument.PATH);
        boolean seedsMain = current == null;
        // Main is written first: a failure between the two commits leaves the composition without the evaluation
        // that selects its components, and the retry writes the tests commit alone.
        boolean completesTests = !seedsMain && sameComposition(current, composition)
                && !hasPath(testsFiles, EvaluationDocument.PATH);
        if (!seedsMain && !completesTests) {
            return List.of();
        }
        List<CommitCommand> commands = new ArrayList<>();
        if (seedsMain) {
            commands.add(new CommitCommand(WorkspaceService.MAIN_BRANCH,
                    "Grade the frontend of the bug-fixing challenge", AUTHOR, EMAIL,
                    mainWrites(composition, mainFiles), moved(mainFiles)));
        }
        commands.add(testsCommit(kind, testsFiles == null ? List.of() : testsFiles));
        return commands;
    }

    /**
     * Tells whether a file of the template belongs to the Java project and so moves under the backend root. The
     * frontend, the private and platform folders, the repository metadata ({@code .gitignore}, license, readme) and
     * what already sits under the backend root stay where they are.
     * @param path a path of the main branch
     * @return true when the file moves to {@code components/api}
     */
    static boolean movesToBackend(String path) {
        if (path == null || path.isBlank() || STAYS.stream().anyMatch(path::startsWith)) {
            return false;
        }
        String name = path.toLowerCase(Locale.ROOT);
        return path.indexOf('/') >= 0 || !(name.startsWith(".git") || name.startsWith("license")
                || name.startsWith("readme"));
    }

    /**
     * What the main commit writes: the composition, the Java project at its new path and the ignore files of the
     * composed repository (the root one also ignores the frontend dependencies, and a copy of the Java one stays
     * under the backend root).
     * @param composition the composition of this seed
     * @param mainFiles the files of the main branch
     * @return the files to write
     */
    private static List<WorkspaceFile> mainWrites(String composition, List<WorkspaceFile> mainFiles) {
        List<WorkspaceFile> writes = new ArrayList<>();
        writes.add(new WorkspaceFile(CompositionDocument.PATH, composition));
        mainFiles.stream().filter(file -> movesToBackend(file.path()) && file.content() != null)
                .forEach(file -> writes.add(new WorkspaceFile(BACKEND_ROOT + "/" + file.path(), file.content())));
        writes.addAll(GeneratedRepositoryGitignore.composedRoot(mainFiles, null, ProgrammingLanguage.JAVA, true));
        return writes;
    }

    /**
     * The paths the main commit removes because they moved.
     * @param mainFiles the files of the main branch
     * @return the old paths of the Java project
     */
    private static List<String> moved(List<WorkspaceFile> mainFiles) {
        return mainFiles.stream().filter(file -> movesToBackend(file.path()) && file.content() != null)
                .map(WorkspaceFile::path).toList();
    }

    /**
     * Tells whether the composition on main is the one this seed writes, however it is formatted.
     * @param current the composition on main
     * @param seeded the composition of this seed
     * @return true when both declare the same document; false when the one on main cannot be read
     */
    private static boolean sameComposition(String current, String seeded) {
        try {
            return CompositionParser.parsePublic(current.getBytes(StandardCharsets.UTF_8)).document().equals(
                    CompositionParser.parsePublic(seeded.getBytes(StandardCharsets.UTF_8)).document());
        } catch (InvalidCompositionException unreadable) {
            return false;
        }
    }

    /**
     * The commit that gives each component its own hidden tests, the evaluation and one suite per component.
     * @param kind the frontend of the challenge, JavaScript or TypeScript
     * @param testsFiles the files of the tests branch, with the {@code tests/} prefix
     * @return the commit
     */
    private static CommitCommand testsCommit(FrontendKind kind, List<WorkspaceFile> testsFiles) {
        List<WorkspaceFile> written = new ArrayList<>();
        List<String> deleted = new ArrayList<>();
        List<String> javaSuites = new ArrayList<>();
        for (WorkspaceFile file : testsFiles) {
            String path = file.path();
            if (path.startsWith(LEGACY_JAVA_HIDDEN) && path.endsWith(".java")) {
                written.add(new WorkspaceFile(BACKEND_HIDDEN + path.substring(LEGACY_JAVA_HIDDEN.length()),
                        file.content()));
                deleted.add(path);
                javaSuites.add(className(path));
            }
        }
        String frontendTest = FRONTEND_HIDDEN + "bug-fix" + (kind == FrontendKind.TYPESCRIPT ? ".test.ts" : ".test.js");
        written.add(new WorkspaceFile(EvaluationDocument.HIDDEN_ROOT + FRONTEND_ID + "/" + frontendTest,
                frontendTestSource()));
        written.add(new WorkspaceFile(EvaluationDocument.PATH, EvaluationDocumentWriter.write(evaluation())));
        String grading = grading(contentAt(testsFiles, GRADING_FILE), javaSuites, frontendTest);
        List<WorkspaceFile> testsBranch = new ArrayList<>(written);
        testsBranch.add(new WorkspaceFile(GRADING_FILE, grading));
        String mapped = SuiteToComponentDerivation.derive(testsBranch).orElse(grading);
        written.add(new WorkspaceFile(GRADING_FILE, mapped));
        return new CommitCommand(WorkspaceService.TESTS_BRANCH, "Give each component its own hidden tests", AUTHOR,
                EMAIL, written, deleted);
    }

    /**
     * The public composition: the Java console backend under {@code components/api} and the frontend with its
     * stack, both with a TEST task. The visible tests of each project are declared in their own folder.
     * @param technology {@code javascript} or {@code typescript}
     * @return the document, as JSON
     */
    static String composition(String technology) {
        return """
                {
                  "composition_version": 2,
                  "catalog_version": 1,
                  "components": [
                    {
                      "id": "api",
                      "technology_id": "java",
                      "runtime_ref": "java",
                      "function": "BACKEND",
                      "mode": "CONSOLE",
                      "root": "components/api",
                      "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
                      "depends_on": [],
                      "tests": [{"id": "api-visible", "task": "test", "path": "components/api/src/test/java"}]
                    },
                    {
                      "id": "web",
                      "technology_id": "%1$s",
                      "runtime_ref": "node",
                      "function": "FRONTEND",
                      "mode": "BROWSER_DEV_SERVER",
                      "root": "frontend",
                      "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
                      "depends_on": [],
                      "tests": [{"id": "web-visible", "task": "test", "path": "frontend/visible"}],
                      "stack_id": "%1$s-frontend"
                    }
                  ]
                }
                """.formatted(technology);
    }

    private static EvaluationDocument evaluation() {
        return new EvaluationDocument(CompositionDocument.VERSION, List.of(BACKEND_ID, FRONTEND_ID), List.of(
                new EvaluationDocument.ComponentEvaluation(BACKEND_ID, BACKEND_ROOT, List.of()),
                new EvaluationDocument.ComponentEvaluation(FRONTEND_ID, "frontend", List.of())));
    }

    /**
     * The grading file with one suite per component. What the template writes before its suites (schema, profile,
     * image, limits) is kept as it is; the suites are replaced, because the template only selects its Java example.
     * @param current the grading file of the template, null when it has none
     * @param javaSuites the hidden Java classes, already moved
     * @param frontendTest the hidden Vitest file, relative to the tests root of the frontend
     * @return the new grading file, without the map of suites to components
     */
    private static String grading(String current, List<String> javaSuites, String frontendTest) {
        String header = Optional.ofNullable(current).map(text -> {
            int suites = text.indexOf(SUITES_LINE);
            return suites < 0 ? text : text.substring(0, suites);
        }).orElse("schemaVersion: 1\nprofile: java21-junit\n");
        String classes = String.join(", ", javaSuites.stream().map(name -> "\"" + name + "\"").toList());
        // A suite that selects nothing cannot belong to a component, so a template without hidden Java tests gets
        // the frontend suite alone; the professor adds the backend suite with the first hidden Java test.
        String backend = javaSuites.isEmpty() ? "" : """
                  - id: backend
                    name: "Backend tests"
                    points: 50
                    scoring: proportional
                    select:
                      classes: [%s]
                """.formatted(classes);
        return (header.endsWith("\n") || header.isEmpty() ? header : header + "\n") + "suites:\n" + backend + """
                  - id: frontend
                    name: "Frontend tests"
                    points: %d
                    scoring: proportional
                    select:
                      classes: ["%s"]
                """.formatted(javaSuites.isEmpty() ? ALL_POINTS : HALF_POINTS, frontendTest);
    }

    /**
     * A hidden frontend test that passes with the template: the default bug is planted in the Java project.
     * @return the source of the test
     */
    static String frontendTestSource() {
        return String.join("\n", "import { describe, expect, it } from 'vitest';", "",
                "describe('frontend', () => {", "",
                "  it('keeps working while the bug is fixed', () => {", "    expect(1 + 1).toBe(2);", "  });",
                "});", "");
    }

    private static String className(String path) {
        String relative = path.substring(LEGACY_JAVA_HIDDEN.length());
        return relative.substring(0, relative.length() - ".java".length()).replace('/', '.');
    }

    private static String contentAt(List<WorkspaceFile> files, String path) {
        return files == null ? null : files.stream().filter(file -> path.equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElse(null);
    }

    private static boolean hasPath(List<WorkspaceFile> files, String path) {
        return files != null && files.stream().anyMatch(file -> path.equals(file.path()));
    }
}
