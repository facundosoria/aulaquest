package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicyParser;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class ChallengeTypeTemplateSeederTest {

    private static final String MAIN_SOURCE = "src/main/java/ar/edu/utn/Main.java";
    private static final String PUBLIC_BUG_FIX_TEST =
            "src/test/java/ar/edu/utn/visible/GeneratedBugFixPublicTest.java";
    private static final String BUG_FIX_TEST = "tests/src/test/java/ar/edu/utn/hidden/GeneratedBugFixTest.java";
    private static final String REFACTORING_POLICY = "tests/refactoring.yml";

    @Test
    void seedsABugAndAHiddenTestForTheGeneratedJavaBugFixTemplate() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(
                ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVA,
                List.of(new WorkspaceFile(MAIN_SOURCE, "package ar.edu.utn;\n\npublic class Main {}\n")),
                List.of());

        assertThat(commands).hasSize(3);
        assertThat(commands.getFirst().branch()).isEqualTo(WorkspaceService.MAIN_BRANCH);
        assertThat(commands.getFirst().files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo(MAIN_SOURCE);
            assertThat(file.content()).contains("public static int sum(int left, int right)")
                    .contains("return left - right;");
        });
        assertThat(commands.get(1).branch()).isEqualTo(WorkspaceService.MAIN_BRANCH);
        assertThat(commands.get(1).files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo(PUBLIC_BUG_FIX_TEST);
            assertThat(file.content()).contains("package ar.edu.utn.visible;")
                    .contains("class GeneratedBugFixPublicTest").contains("Main.sum(3, 4)");
        });
        assertThat(commands.get(2).branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
        assertThat(commands.get(2).files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo(BUG_FIX_TEST);
            assertThat(file.content()).contains("Main.sum(2, 3)").contains("assertEquals(5");
        });
    }

    @Test
    void addsTheHiddenTestOnARetryAfterTheBuggyStarterWasAlreadyCommitted() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(
                ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVA,
                List.of(new WorkspaceFile(MAIN_SOURCE, "package ar.edu.utn;\npublic class Main {\n"
                        + "public static int sum(int left, int right) { return left - right; }\n}")),
                List.of());

        assertThat(commands).hasSize(2);
        assertThat(commands.getFirst().branch()).isEqualTo(WorkspaceService.MAIN_BRANCH);
        assertThat(commands.getFirst().files()).singleElement().extracting(WorkspaceFile::path)
                .isEqualTo(PUBLIC_BUG_FIX_TEST);
        assertThat(commands.get(1).branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
        assertThat(commands.get(1).files()).singleElement().extracting(WorkspaceFile::path).isEqualTo(BUG_FIX_TEST);
    }

    @Test
    void seededPublicTestSitsWhereTheBugFixSaveValidationLooksForIt() {
        ProjectLayout layout = JavaProjectLayout.INSTANCE;
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVA, List.of(new WorkspaceFile(MAIN_SOURCE,
                        "package ar.edu.utn;\n\npublic class Main {}\n")),
                List.of());

        WorkspaceFile publicTest = commands.stream().filter(c -> WorkspaceService.MAIN_BRANCH.equals(c.branch()))
                .flatMap(c -> c.files().stream()).filter(f -> !MAIN_SOURCE.equals(f.path())).findFirst()
                .orElseThrow();

        assertThat(publicTest.path()).startsWith(layout.publicTestsRoot() + "/")
                .startsWith(layout.visibleTestsDirectory() + "/");
        assertThat(layout.isTestSourceName(publicTest.path())).isTrue();
        assertThat(publicTest.path()).doesNotStartWith(layout.hiddenTestsRoot());
        assertThat(publicTest.content()).isNotBlank();
    }

    @Test
    void doesNotDuplicateOrReplaceAnExistingPublicTest() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(
                ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVA,
                List.of(new WorkspaceFile(MAIN_SOURCE, "package ar.edu.utn;\npublic class Main {\n"
                                + "public static int sum(int left, int right) { return left - right; }\n}"),
                        new WorkspaceFile(PUBLIC_BUG_FIX_TEST, "authored public test")),
                List.of(new WorkspaceFile(BUG_FIX_TEST, "authored hidden test")));

        assertThat(commands).isEmpty();
    }

    @Test
    void preservesAProvidedBugFixImplementationInsteadOfAddingAnUnrelatedTest() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(
                ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVA,
                List.of(new WorkspaceFile(MAIN_SOURCE, "package ar.edu.utn; public class Main {"
                        + " public static int sum(int left, int right) { return left + right; } }")),
                List.of());

        assertThat(commands).isEmpty();
    }

    @Test
    void addsAValidDefaultRefactoringPolicyWithoutReplacingExistingFiles() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(
                ChallengeType.REFACTORING, ProgrammingLanguage.JAVA, List.of(), List.of());

        assertThat(commands).singleElement().satisfies(command -> {
            assertThat(command.branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
            assertThat(command.files()).singleElement().satisfies(file -> {
                assertThat(file.path()).isEqualTo(REFACTORING_POLICY);
                assertThatCode(() -> RefactoringPolicyParser.parse(file.content())).doesNotThrowAnyException();
            });
        });

        assertThat(ChallengeTypeTemplateSeeder.commands(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA,
                List.of(), List.of(new WorkspaceFile(REFACTORING_POLICY, "authored policy")))).isEmpty();
    }

    @Test
    void seedsTheRefactoringPolicyForEveryLanguage() {
        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVASCRIPT, ProgrammingLanguage.TYPESCRIPT)) {
            assertThat(ChallengeTypeTemplateSeeder.commands(ChallengeType.REFACTORING, language, List.of(), List.of()))
                    .singleElement().satisfies(command -> {
                        assertThat(command.branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
                        assertThat(command.files()).singleElement().extracting(WorkspaceFile::path)
                                .isEqualTo(REFACTORING_POLICY);
                    });
        }
    }

    private static final String GRADING_FILE = "tests/grading.yml";
    private static final String GRADING = "suites:\n  - id: example\n    select:\n"
            + "      classes: [\"ar.edu.utn.hidden.MainTest\"]\n";

    @Test
    void selectsTheSeededHiddenTestInTheGradingSuite() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVA, List.of(new WorkspaceFile(MAIN_SOURCE,
                        "package ar.edu.utn;\n\npublic class Main {}\n")),
                List.of(new WorkspaceFile(GRADING_FILE, GRADING)));

        CommitCommand grading = commands.getLast();
        assertThat(grading.branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
        assertThat(grading.files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo(GRADING_FILE);
            assertThat(file.content()).contains("classes: [\"ar.edu.utn.hidden.MainTest\", "
                    + "\"ar.edu.utn.hidden.GeneratedBugFixTest\"]");
        });
    }

    @Test
    void selectsTheSeededHiddenTestOnlyOnce() {
        String selected = GRADING.replace("]", ", \"ar.edu.utn.hidden.GeneratedBugFixTest\"]");
        assertThat(ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                List.of(new WorkspaceFile(MAIN_SOURCE, "package ar.edu.utn;\npublic class Main {\n"
                        + "public static int sum(int left, int right) { return left - right; }\n}"),
                        new WorkspaceFile(PUBLIC_BUG_FIX_TEST, "public test")),
                List.of(new WorkspaceFile(BUG_FIX_TEST, "hidden test"),
                        new WorkspaceFile(GRADING_FILE, selected)))).isEmpty();
    }

    /** Main branch of the Java + TypeScript composite base template (pinned commit c912a0dd), Java side verbatim. */
    private static final List<WorkspaceFile> COMPOSITE_MAIN = List.of(
            new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("README.md", "# Challenge"),
            new WorkspaceFile(MAIN_SOURCE, """
                    package ar.edu.utn;

                    public final class Main {
                        private Main() {
                        }

                        public static void main(String[] args) {
                            System.out.println("Practical challenge");
                        }
                    }
                    """),
            new WorkspaceFile("frontend/package.json", "{}"),
            new WorkspaceFile("frontend/src/main.ts", "const app = document.querySelector('#app');"),
            new WorkspaceFile("frontend/visible/dom.test.ts", "import { it } from 'vitest';"),
            new WorkspaceFile("frontend/vitest.config.ts", "export default {};"));

    /** Tests branch of the same composite: its example hidden test and the grading file that selects it. */
    private static final List<WorkspaceFile> COMPOSITE_TESTS = List.of(
            new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/MainTest.java", "class MainTest {}"),
            new WorkspaceFile(GRADING_FILE, "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: example\n"
                    + "    points: 100\n    select:\n      classes: [\"ar.edu.utn.hidden.MainTest\"]\n"));

    @Test
    void seedsTheJavaSideOfACompositeTemplateAndLeavesTheFrontendAlone() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVA, COMPOSITE_MAIN, COMPOSITE_TESTS);

        assertThat(commands).flatExtracting(CommitCommand::files).extracting(WorkspaceFile::path)
                .containsExactly(MAIN_SOURCE, PUBLIC_BUG_FIX_TEST, BUG_FIX_TEST, GRADING_FILE)
                .noneMatch(path -> path.startsWith("frontend/"));
        assertThat(commands.getFirst().files().getFirst().content()).contains("public final class Main")
                .contains("return left - right;");
        assertThat(commands.getLast().files().getFirst().content())
                .contains("[\"ar.edu.utn.hidden.MainTest\", \"ar.edu.utn.hidden.GeneratedBugFixTest\"]");
    }

    @Test
    void theSeededCompositeIsADraftWhosePrivateTestCanDetectTheBug() {
        java.util.Map<String, WorkspaceFile> tree = new java.util.LinkedHashMap<>();
        java.util.stream.Stream.concat(COMPOSITE_MAIN.stream(), COMPOSITE_TESTS.stream())
                .forEach(file -> tree.put(file.path(), file));
        ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA, COMPOSITE_MAIN,
                COMPOSITE_TESTS).stream().flatMap(command -> command.files().stream())
                .forEach(file -> tree.put(file.path(), file));

        var draft = ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot.of(List.copyOf(tree.values()));

        assertThat(draft.problems()).isEmpty();
        assertThat(draft.misplacedTests()).isEmpty();
        assertThat(draft.privateClasses()).contains("ar.edu.utn.hidden.GeneratedBugFixTest");
        assertThat(draft.production()).extracting(WorkspaceFile::path).contains("frontend/visible/dom.test.ts");
    }

    private static final String JS_SOURCE = "src/index.js";
    private static final String JS_GRADING = "schemaVersion: 1\nprofile: node22-vitest\nlimits:\n"
            + "  timeoutSec: 60\n  memoryMb: 512\nsuites:\n  - id: greeting\n    name: Greeting contract\n"
            + "    points: 100\n    select:\n      classes:\n        - hidden/index.spec.js\n      methods:\n"
            + "        - keeps the supplied name intact\n    scoring: all_or_nothing\n";
    private static final List<WorkspaceFile> JS_MAIN = List.of(
            new WorkspaceFile(JS_SOURCE, "export function greet(name) {\n  return `Hello, ${name}!`;\n}\n"),
            new WorkspaceFile("visible/index.test.js", "// visible\n"));
    private static final List<WorkspaceFile> JS_TESTS = List.of(
            new WorkspaceFile("tests/hidden/index.spec.js", "// hidden\n"),
            new WorkspaceFile(GRADING_FILE, JS_GRADING));

    @Test
    void seedsABuggySumAndItsTestsForTheJavaScriptBugFixTemplate() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVASCRIPT, JS_MAIN, JS_TESTS);

        assertThat(commands).extracting(CommitCommand::branch).containsExactly(WorkspaceService.MAIN_BRANCH,
                WorkspaceService.MAIN_BRANCH, WorkspaceService.TESTS_BRANCH, WorkspaceService.TESTS_BRANCH);
        assertThat(commands.getFirst().files().getFirst().content()).contains("export function greet")
                .contains("export function sum(left, right)").contains("return left - right;");
        assertThat(commands.get(1).files().getFirst().path()).isEqualTo("visible/bug-fix.test.js");
        assertThat(commands.get(2).files().getFirst().path()).isEqualTo("tests/hidden/bug-fix.spec.js");
        WorkspaceFile grading = commands.getLast().files().getFirst();
        assertThat(grading.path()).isEqualTo(GRADING_FILE);
        // The base template's suite filters its example by method, so the seeded test gets a suite of its own, the
        // example keeps its filter and the points still add up to 100.
        assertThat(grading.content()).startsWith("schemaVersion: 1\nprofile: node22-vitest\nlimits:\n"
                + "  timeoutSec: 60\n  memoryMb: 512\nsuites:\n")
                .contains("  - id: greeting\n    name: Greeting contract\n    points: 30\n")
                .contains("  - id: bug-fix\n    name: Sum regression\n    points: 70\n    select:\n      classes:\n"
                        + "        - hidden/bug-fix.spec.js\n")
                .contains("      methods:\n        - keeps the supplied name intact\n");
        assertThat(commands.get(2).files().getFirst().content())
                .contains("await import(pathToFileURL(resolve('src/index.js')).href)");
    }

    @Test
    void givesTheSeededJavaScriptTestAllThePointsWithoutTheExampleHiddenTest() {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVASCRIPT, JS_MAIN, List.of(new WorkspaceFile(GRADING_FILE,
                        JS_GRADING.replace("\n", "\r\n"))));

        String grading = commands.getLast().files().getFirst().content();
        assertThat(grading).contains("  - id: bug-fix\r\n    name: Sum regression\r\n    points: 100\r\n")
                .doesNotContain("id: greeting");
    }

    private static String seededJavaScriptGrading(String grading) {
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVASCRIPT, JS_MAIN, List.of(new WorkspaceFile("tests/hidden/index.spec.js",
                        "// hidden\n"), new WorkspaceFile(GRADING_FILE, grading)));
        return commands.stream().flatMap(command -> command.files().stream())
                .filter(file -> GRADING_FILE.equals(file.path())).map(WorkspaceFile::content).findFirst()
                .orElse(null);
    }

    @Test
    void keepsEveryKeyAfterTheSuitesBlockOfTheJavaScriptGradingFile() {
        String grading = JS_GRADING + "# kept comment\nsuite_to_component: # generated by Practical\n"
                + "  greeting: app\nextra: value\n";

        String seeded = seededJavaScriptGrading(grading);

        assertThat(seeded).startsWith("schemaVersion: 1\nprofile: node22-vitest\nlimits:\n")
                .contains("  - id: bug-fix\n").contains("        - keeps the supplied name intact\n")
                .endsWith("# kept comment\nsuite_to_component: # generated by Practical\n  greeting: app\n"
                        + "extra: value\n");
    }

    @Test
    void sharesThePointsLeftByTheSeededSuiteAmongEverySuiteThatSelectsSomething() {
        String grading = "schemaVersion: 1\nprofile: node22-vitest\nsuites:\n"
                + "  - id: a\n    points: 60\n    select:\n      classes:\n        - hidden/index.spec.js\n"
                + "  - id: b\n    points: 40\n    select:\n      classes:\n        - hidden/index.spec.js\n";

        String seeded = seededJavaScriptGrading(grading);

        assertThat(seeded).contains("  - id: a\n    points: 18\n").contains("  - id: b\n    points: 12\n")
                .contains("  - id: bug-fix\n    name: Sum regression\n    points: 70\n");
    }

    @Test
    void givesTheSeededSuiteAllThePointsWhenTheGradingFileHasNoSuites() {
        assertThat(seededJavaScriptGrading("schemaVersion: 1\nprofile: node22-vitest\nsuites: []\n"))
                .isEqualTo("schemaVersion: 1\nprofile: node22-vitest\nsuites:\n  - id: bug-fix\n"
                        + "    name: Sum regression\n    points: 100\n    select:\n      classes:\n"
                        + "        - hidden/bug-fix.spec.js\n    scoring: all_or_nothing\n");
        assertThat(seededJavaScriptGrading("schemaVersion: 1\nprofile: node22-vitest\n"
                + "suite_to_component:\n  x: app\n"))
                .startsWith("schemaVersion: 1\nprofile: node22-vitest\nsuites:\n  - id: bug-fix\n")
                .endsWith("    scoring: all_or_nothing\nsuite_to_component:\n  x: app\n");
    }

    @Test
    void leavesAJavaScriptGradingFileItCannotEditSafelyAsItIs() {
        // An indentless sequence, a suite without whole points and an unreadable file are left as they are.
        assertThat(seededJavaScriptGrading("schemaVersion: 1\nsuites:\n- id: greeting\n  points: 100\n"
                + "  select:\n    classes:\n      - hidden/index.spec.js\n")).isNull();
        assertThat(seededJavaScriptGrading("schemaVersion: 1\nsuites:\n  - id: greeting\n    points: 12.5\n"
                + "    select:\n      classes:\n        - hidden/index.spec.js\n")).isNull();
        assertThat(seededJavaScriptGrading("schemaVersion: 1\nsuites: [\n")).isNull();
    }

    @Test
    void leavesAnAlreadySeededJavaScriptTemplateAlone() {
        java.util.Map<String, WorkspaceFile> main = new java.util.LinkedHashMap<>();
        java.util.Map<String, WorkspaceFile> tests = new java.util.LinkedHashMap<>();
        JS_MAIN.forEach(file -> main.put(file.path(), file));
        JS_TESTS.forEach(file -> tests.put(file.path(), file));
        ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVASCRIPT, JS_MAIN,
                JS_TESTS).forEach(command -> command.files().forEach(file ->
                        (WorkspaceService.MAIN_BRANCH.equals(command.branch()) ? main : tests)
                                .put(file.path(), file)));

        assertThat(ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVASCRIPT,
                List.copyOf(main.values()), List.copyOf(tests.values()))).isEmpty();
    }

    @Test
    void doesNotTouchAJavaScriptStarterThatAlreadyDefinesSum() {
        assertThat(ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVASCRIPT,
                List.of(new WorkspaceFile(JS_SOURCE, "export function sum(a, b) { return a + b; }\n")), JS_TESTS))
                .isEmpty();
    }

    /**
     * Running the seeded tests needs a JDK build and a Node toolchain, which a unit test does not have, so this checks
     * the content structurally: the hidden test of each language the seeder controls asserts a sum that the planted
     * subtraction does not produce, and the seeded source really subtracts.
     */
    @Test
    void theDefaultHiddenTestOfEveryLanguageTheSeederControlsFailsOnThePlantedCode() {
        java.util.regex.Pattern javaAssertion = java.util.regex.Pattern
                .compile("assertEquals\\((-?\\d+), Main\\.sum\\((-?\\d+), (-?\\d+)\\)\\)");
        java.util.regex.Pattern jsAssertion = java.util.regex.Pattern
                .compile("expect\\(sum\\((-?\\d+), (-?\\d+)\\)\\)\\.toBe\\((-?\\d+)\\)");
        int checked = 0;
        for (ProgrammingLanguage language : ProgrammingLanguage.values()) {
            if (!ChallengeTypeTemplateSeeder.seedsBugFix(language)) {
                continue;
            }
            boolean java = language == ProgrammingLanguage.JAVA;
            List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, language,
                    java ? List.of(new WorkspaceFile(MAIN_SOURCE, "package ar.edu.utn;\n\npublic class Main {}\n"))
                            : JS_MAIN, java ? List.of() : JS_TESTS);
            String hidden = commands.stream().filter(c -> WorkspaceService.TESTS_BRANCH.equals(c.branch()))
                    .flatMap(c -> c.files().stream()).filter(f -> f.path().toLowerCase().contains("bug"))
                    .findFirst().orElseThrow().content();
            var matcher = (java ? javaAssertion : jsAssertion).matcher(hidden);
            assertThat(matcher.find()).as(language.name()).isTrue();
            int expected = Integer.parseInt(matcher.group(java ? 1 : 3));
            int left = Integer.parseInt(matcher.group(java ? 2 : 1));
            int right = Integer.parseInt(matcher.group(java ? 3 : 2));
            assertThat(commands.getFirst().files().getFirst().content()).as(language.name())
                    .contains("return left - right;");
            assertThat(left - right).as(language + " planted result").isNotEqualTo(expected);
            assertThat(left + right).as(language + " fixed result").isEqualTo(expected);
            checked++;
        }
        assertThat(checked).isGreaterThanOrEqualTo(2);
    }

    @Test
    void doesNotSeedOtherTypesOrLanguages() {
        assertThat(ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP,
                List.of(), List.of())).isEmpty();
        assertThat(ChallengeTypeTemplateSeeder.commands(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA, List.of(), List.of())).isEmpty();
    }
}
