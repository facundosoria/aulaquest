package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Seeds generated templates: Java and JavaScript bug-fixing content and the
 * refactoring policy. See {@link #seedJavaScriptBugFix} for the JavaScript
 * base template shape the seed expects.
 */
@SuppressWarnings("PMD.CommentSize")
final class ChallengeTypeTemplateSeeder {

    /** Author of the platform commits. */
    private static final String AUTHOR = "Platform";

    /** E-mail of the platform commits. */
    private static final String EMAIL = "platform@localhost";

    /** Java starter source used by Java bug-fixing challenges. */
    private static final String MAIN_SOURCE = "src/main/java/ar/edu/utn/Main.java";

    /** Hidden regression test path stored on the tests branch. */
    private static final String BUG_FIX_TEST = "tests/src/test/java/ar/edu/utn/hidden/GeneratedBugFixTest.java";

    /**
     * Public regression test path stored on the main branch, under the visible folder of the Java layout.
     * It sits below the layout's public tests root, which is what saving a bug-fixing template requires.
     */
    private static final String PUBLIC_BUG_FIX_TEST =
            "src/test/java/ar/edu/utn/visible/GeneratedBugFixPublicTest.java";

    /** Grading configuration of the tests branch. */
    private static final String GRADING_FILE = "tests/grading.yml";

    /** Fully qualified name of the hidden regression test. */
    private static final String BUG_FIX_CLASS = "ar.edu.utn.hidden.GeneratedBugFixTest";

    /** The inline list of classes a suite of the grading configuration selects. */
    private static final Pattern SELECTED_CLASSES = Pattern.compile("(classes:\\s*\\[)([^\\]]*)(\\])");

    /** Refactoring policy path stored on the tests branch. */
    private static final String REFACTORING_POLICY = "tests/refactoring.yml";

    /** Placeholder policy required for a generated refactoring challenge. */
    private static final String DEFAULT_REFACTORING_POLICY = """
            schema_version: 1
            type: REFACTORING
            behavior:
              require_all_regression_tests_pass: true
            maintainability:
              require_improvement: true
              complexity:
                min_improvement_pct: 10
              style:
                max_regression_pct: 0
            """;

    /** Regression assertion that fails against the seeded starter implementation. */
    private static final String BUG_FIX_TEST_CONTENT = """
            package ar.edu.utn.hidden;

            import ar.edu.utn.Main;
            import org.junit.jupiter.api.Test;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            class GeneratedBugFixTest {
                @Test
                void sumAddsBothArguments() {
                    assertEquals(5, Main.sum(2, 3));
                }
            }
            """;

    /** Public regression assertion, visible to the student, that fails against the seeded starter. */
    private static final String PUBLIC_BUG_FIX_TEST_CONTENT = """
            package ar.edu.utn.visible;

            import ar.edu.utn.Main;
            import org.junit.jupiter.api.Test;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            class GeneratedBugFixPublicTest {
                @Test
                void sumReturnsTheTotalOfTwoPositiveNumbers() {
                    assertEquals(7, Main.sum(3, 4));
                }
            }
            """;

    /** Seeded method deliberately returns the wrong result until the student fixes it. */
    private static final String BUGGY_SUM = """
            /** Returns the sum of two integers. */
            public static int sum(int left, int right) {
                return left - right;
            }
            """;

    /** Detects a sum implementation already supplied by a custom base template. */
    private static final Pattern SUM_METHOD = Pattern.compile("\\bsum\\s*\\(");

    /** JavaScript starter source of the base template; the planted bug is added to it. */
    private static final String JS_SOURCE = "src/index.js";

    /** Public regression test of a JavaScript bug-fixing template, under the visible root of its layout. */
    private static final String JS_PUBLIC_TEST = "visible/bug-fix.test.js";

    /** Hidden regression test of a JavaScript bug-fixing template, on the tests branch. */
    private static final String JS_HIDDEN_TEST = "tests/hidden/bug-fix.spec.js";

    /** The hidden test as the suite selects it: the Sandbox strips {@code tests/} from its path. */
    private static final String JS_HIDDEN_SELECTOR = "hidden/bug-fix.spec.js";

    /** Seeded JavaScript function that returns the wrong result until the student fixes it. */
    private static final String JS_BUGGY_SUM = """
            /** Returns the sum of two numbers. */
            export function sum(left, right) {
              return left - right;
            }
            """;

    /** Public JavaScript regression test, visible to the student, that fails against the seeded starter. */
    private static final String JS_PUBLIC_TEST_CONTENT = """
            import { expect, test } from 'vitest';
            import { sum } from '../src/index.js';

            test('sum returns the total of two positive numbers', () => {
              expect(sum(3, 4)).toBe(7);
            });
            """;

    /**
     * Hidden JavaScript regression test that fails against the seeded starter. It imports the source the way the
     * base template's own hidden example does: the Sandbox strips {@code tests/} before overlaying the suite onto the
     * project root, so a relative import would not resolve from both places.
     */
    private static final String JS_HIDDEN_TEST_CONTENT = """
            import { expect, test } from 'vitest';
            import { resolve } from 'node:path';
            import { pathToFileURL } from 'node:url';

            // Sandbox strips tests/ before overlaying the suite onto the project root.
            const { sum } = await import(pathToFileURL(resolve('src/index.js')).href);

            test('sum adds both arguments', () => {
              expect(sum(2, 3)).toBe(5);
            });
            """;



    /** Detects a JavaScript sum function already supplied by a custom base template. */
    private static final Pattern JS_SUM = Pattern.compile("\\bsum\\s*\\(");

    private ChallengeTypeTemplateSeeder() {
    }

    /**
     * Tells whether this seeder plants the default bug-fixing content of a language.
     * @param language source language
     * @return true for Java and JavaScript; the base templates of the other languages already fail their hidden test
     */
    static boolean seedsBugFix(ProgrammingLanguage language) {
        return language == ProgrammingLanguage.JAVA || language == ProgrammingLanguage.JAVASCRIPT;
    }

    /**
     * Creates idempotent commits for the default Java bug-fixing content and the refactoring policy of any language.
     * Existing custom files are preserved. The bug-fixing tests are added only when this method
     * adds the deliberately broken starter implementation they check. Both a public and a hidden test are
     * seeded: saving a bug-fixing template requires at least one public test under the visible root.
     * @param type challenge type
     * @param language source language
     * @param mainFiles current main-branch files
     * @param testsFiles current tests-branch files
     * @return commits for changed branches, or an empty list for other challenge types
     */
    static List<CommitCommand> commands(
            ChallengeType type,
            ProgrammingLanguage language,
            List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> testsFiles) {
        List<CommitCommand> commands = new ArrayList<>();
        if (type == ChallengeType.REFACTORING) {
            // The policy manifest is the same for every language, so it is seeded for all of them.
            seedRefactoring(testsFiles, commands);
        } else if (type == ChallengeType.BUG_FIXING && language == ProgrammingLanguage.JAVA) {
            seedBugFix(mainFiles, testsFiles, commands);
        } else if (type == ChallengeType.BUG_FIXING && language == ProgrammingLanguage.JAVASCRIPT) {
            seedJavaScriptBugFix(mainFiles, testsFiles, commands);
        }
        return List.copyOf(commands);
    }

    /**
     * Plants a bug in the JavaScript starter, as the Java seed does: the base template ships a correct {@code greet}
     * and a hidden test that passes, so a draft made from it has no test that detects a bug. The seed adds a
     * {@code sum} function that subtracts, a public and a hidden test, and selects the hidden one in the suite.
     * A starter that already has a {@code sum} (an edited template) is left alone.
     *
     * <p>It is written for the shape of the pinned JavaScript base template: an ES module {@code src/index.js},
     * public tests under {@code visible/}, hidden tests under {@code tests/hidden/} selected as {@code hidden/<file>}
     * by a {@code node22-vitest} grading file. A custom base template with another shape gets the same files at those
     * paths, and its grading file only changes when its suites block can be replaced safely.
     * @param mainFiles current main-branch files
     * @param testsFiles current tests-branch files
     * @param commands the commits being collected
     */
    private static void seedJavaScriptBugFix(
            List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> testsFiles,
            List<CommitCommand> commands) {
        String current = contentAt(mainFiles, JS_SOURCE);
        String seeded = withJavaScriptBuggySum(current);
        if (seeded != null) {
            commands.add(new CommitCommand(WorkspaceService.MAIN_BRANCH, "Seed a bug-fixing starter", AUTHOR,
                    EMAIL, List.of(new WorkspaceFile(JS_SOURCE, seeded)), List.of()));
        }
        boolean seededStarter = seeded != null
                || current != null && JS_SUM.matcher(current).find() && current.contains("return left - right;");
        if (!seededStarter) {
            return;
        }
        if (!hasPath(mainFiles, JS_PUBLIC_TEST)) {
            commands.add(new CommitCommand(WorkspaceService.MAIN_BRANCH, "Add a public bug-fixing regression test",
                    AUTHOR, EMAIL,
                    List.of(new WorkspaceFile(JS_PUBLIC_TEST, JS_PUBLIC_TEST_CONTENT)), List.of()));
        }
        if (!hasPath(testsFiles, JS_HIDDEN_TEST)) {
            commands.add(new CommitCommand(WorkspaceService.TESTS_BRANCH, "Add a hidden bug-fixing regression test",
                    AUTHOR, EMAIL,
                    List.of(new WorkspaceFile(JS_HIDDEN_TEST, JS_HIDDEN_TEST_CONTENT)), List.of()));
        }
        selectJavaScriptBugFixTest(testsFiles, commands);
    }

    /**
     * Gives the hidden JavaScript test a suite of its own in the grading configuration, through
     * {@link JavaScriptBugFixSuites}: only the suites block changes, the suites already there keep their selectors and
     * share the points left by the seeded one, and a file that cannot be edited safely is left as it is.
     * @param testsFiles current tests-branch files
     * @param commands the commits being collected
     */
    private static void selectJavaScriptBugFixTest(List<WorkspaceFile> testsFiles, List<CommitCommand> commands) {
        java.util.Set<String> paths = testsFiles == null ? java.util.Set.of() : testsFiles.stream()
                .map(WorkspaceFile::path).collect(java.util.stream.Collectors.toSet());
        JavaScriptBugFixSuites.withSeededSuite(contentAt(testsFiles, GRADING_FILE), JS_HIDDEN_SELECTOR, paths)
                .ifPresent(updated -> commands.add(new CommitCommand(WorkspaceService.TESTS_BRANCH,
                        "Select the hidden bug-fixing test", AUTHOR, EMAIL,
                        List.of(new WorkspaceFile(GRADING_FILE, updated)), List.of())));
    }

    private static String withJavaScriptBuggySum(String source) {
        if (source != null && JS_SUM.matcher(source).find()) {
            return null;
        }
        if (source == null || source.isBlank()) {
            return JS_BUGGY_SUM;
        }
        return source + (source.endsWith("\n") ? "\n" : "\n\n") + JS_BUGGY_SUM;
    }

    private static void seedBugFix(
            List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> testsFiles,
            List<CommitCommand> commands) {
        String current = contentAt(mainFiles, MAIN_SOURCE);
        String seeded = withBuggySum(current);
        if (seeded != null) {
            commands.add(new CommitCommand(WorkspaceService.MAIN_BRANCH, "Seed a bug-fixing starter", AUTHOR,
                    EMAIL, List.of(new WorkspaceFile(MAIN_SOURCE, seeded)), List.of()));
        }
        boolean seededStarter = seeded != null || hasSeededBug(current);
        if (seededStarter && !hasPath(mainFiles, PUBLIC_BUG_FIX_TEST)) {
            commands.add(new CommitCommand(WorkspaceService.MAIN_BRANCH, "Add a public bug-fixing regression test",
                    AUTHOR, EMAIL,
                    List.of(new WorkspaceFile(PUBLIC_BUG_FIX_TEST, PUBLIC_BUG_FIX_TEST_CONTENT)), List.of()));
        }
        if (seededStarter && !hasPath(testsFiles, BUG_FIX_TEST)) {
            commands.add(new CommitCommand(WorkspaceService.TESTS_BRANCH, "Add a hidden bug-fixing regression test",
                    AUTHOR, EMAIL, List.of(new WorkspaceFile(BUG_FIX_TEST, BUG_FIX_TEST_CONTENT)),
                    List.of()));
        }
        if (seededStarter) {
            selectBugFixTest(testsFiles, commands);
        }
    }

    /**
     * Adds the seeded hidden test to the suite of the grading configuration. The base template selects its own
     * example class only, so a test it does not name is never run and no private test would detect the bug.
     * @param testsFiles current tests-branch files
     * @param commands the commits being collected
     */
    private static void selectBugFixTest(List<WorkspaceFile> testsFiles, List<CommitCommand> commands) {
        String grading = contentAt(testsFiles, GRADING_FILE);
        if (grading == null || grading.contains(BUG_FIX_CLASS)) {
            return;
        }
        Matcher classes = SELECTED_CLASSES.matcher(grading);
        if (!classes.find()) {
            return;
        }
        String separator = classes.group(2).isBlank() ? "" : ", ";
        String updated = grading.substring(0, classes.end(2)) + separator + "\"" + BUG_FIX_CLASS + "\""
                + grading.substring(classes.end(2));
        commands.add(new CommitCommand(WorkspaceService.TESTS_BRANCH, "Select the hidden bug-fixing test", AUTHOR,
                EMAIL, List.of(new WorkspaceFile(GRADING_FILE, updated)), List.of()));
    }

    private static String withBuggySum(String source) {
        if (source != null && SUM_METHOD.matcher(source).find()) {
            return null;
        }
        if (source == null || source.isBlank()) {
            return "package ar.edu.utn;\n\npublic class Main {\n" + BUGGY_SUM + "}\n";
        }
        int closingBrace = source.lastIndexOf('}');
        if (closingBrace < 0 || !source.matches("(?s).*\\bclass\\s+Main\\b.*")) {
            return null;
        }
        return source.substring(0, closingBrace) + BUGGY_SUM + source.substring(closingBrace);
    }

    private static boolean hasSeededBug(String source) {
        return source != null && SUM_METHOD.matcher(source).find() && source.contains("return left - right;");
    }

    private static void seedRefactoring(List<WorkspaceFile> testsFiles, List<CommitCommand> commands) {
        if (hasPath(testsFiles, REFACTORING_POLICY)) {
            return;
        }
        commands.add(new CommitCommand(WorkspaceService.TESTS_BRANCH, "Add a default refactoring policy", AUTHOR,
                EMAIL, List.of(new WorkspaceFile(REFACTORING_POLICY, DEFAULT_REFACTORING_POLICY)),
                List.of()));
    }

    private static String contentAt(List<WorkspaceFile> files, String path) {
        if (files == null) {
            return null;
        }
        return files.stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content).findFirst()
                .orElse(null);
    }

    private static boolean hasPath(List<WorkspaceFile> files, String path) {
        return files != null && files.stream().anyMatch(file -> path.equals(file.path()));
    }
}
