package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.EvaluationDocumentWriter;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class SpringBootBugFixSeedTest {

    private static final String ROOT = "components/api/";

    /** The main branch of a Spring Boot challenge after the stack layout, as the base template ships it. */
    private static final List<WorkspaceFile> MAIN = List.of(
            new WorkspaceFile(".tpi/composition.json", "{}"),
            new WorkspaceFile(ROOT + "pom.xml", "<project/>"),
            new WorkspaceFile(ROOT + "README.md", "readme"),
            new WorkspaceFile(ROOT + "src/main/java/ar/edu/utn/Application.java", "class Application {}"),
            new WorkspaceFile(ROOT + "src/main/java/ar/edu/utn/student/Student.java", "class Student {}"),
            new WorkspaceFile(ROOT + "src/main/java/ar/edu/utn/student/StudentService.java", "class StudentService {}"),
            new WorkspaceFile(ROOT + "src/main/resources/application.properties", "server.port=8080"),
            new WorkspaceFile(ROOT + "src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java", "class V {}"));

    /** Its tests branch, before the relocation moves the classic hidden tests under the component. */
    private static final List<WorkspaceFile> TESTS = List.of(
            new WorkspaceFile("tests/grading.yml", """
                    schemaVersion: 1
                    profile: java21-spring
                    limits:
                      timeoutSec: 120
                    suites:
                      - id: student
                        points: 100
                        select:
                          classes:
                            - ar.edu.utn.hidden.StudentPrefixHiddenTest
                    """),
            new WorkspaceFile("tests/reference/ar/edu/utn/student/StudentService.java", "// reference"),
            new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java", "// hidden"));

    @Test
    void seedsOnlyTheSpringBootStacks() {
        assertThat(SpringBootBugFixSeed.seeds("spring-boot")).isTrue();
        assertThat(SpringBootBugFixSeed.seeds("spring-boot-jpa-h2")).isTrue();
        assertThat(SpringBootBugFixSeed.seeds("aspnet-core")).isFalse();
        assertThat(SpringBootBugFixSeed.seeds(null)).isFalse();
    }

    @Test
    void replacesTheGenericExerciseWithTheSeededBugOnMain() {
        CommitCommand main = SpringBootBugFixSeed.commands(MAIN, TESTS).get(0);

        assertThat(main.branch()).isEqualTo(WorkspaceService.MAIN_BRANCH);
        assertThat(main.files()).extracting(WorkspaceFile::path).containsExactly(SpringBootBugFixSeed.CALCULATOR,
                ROOT + "src/test/java/ar/edu/utn/visible/ShippingCalculatorVisibleTest.java");
        assertThat(main.files().get(0).content()).contains("cartTotalCents > freeShippingThresholdCents");
        assertThat(main.deletedPaths()).containsExactlyInAnyOrder(
                ROOT + "src/main/java/ar/edu/utn/student/Student.java",
                ROOT + "src/main/java/ar/edu/utn/student/StudentService.java",
                ROOT + "src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java");
    }

    @Test
    void putsThePrivateTestsUnderTheComponentAndDropsTheTemplateOnes() {
        CommitCommand tests = SpringBootBugFixSeed.commands(MAIN, TESTS).get(1);

        assertThat(tests.branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
        assertThat(tests.files()).extracting(WorkspaceFile::path).containsExactly(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java",
                "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java",
                "tests/grading.yml");
        assertThat(tests.deletedPaths()).containsExactlyInAnyOrder(
                "tests/reference/ar/edu/utn/student/StudentService.java",
                "tests/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java");
    }

    @Test
    void keepsTheHeaderOfTheGradingFileAndSelectsTheSeededClasses() {
        String grading = gradingOf(SpringBootBugFixSeed.commands(MAIN, TESTS));

        assertThat(grading).startsWith("schemaVersion: 1\nprofile: java21-spring\nlimits:\n  timeoutSec: 120\n")
                .contains("- ar.edu.utn.hidden.ShippingBoundaryTest", "- ar.edu.utn.hidden.ShippingRulesTest")
                .doesNotContain("StudentPrefixHiddenTest");
    }

    @Test
    void mapsEachSuiteToTheBackendWhenTheEvaluationSelectsComponents() {
        List<WorkspaceFile> tests = new ArrayList<>(TESTS);
        tests.add(new WorkspaceFile(EvaluationDocument.PATH, EvaluationDocumentWriter.write(new EvaluationDocument(
                CompositionDocument.VERSION, List.of("api"),
                List.of(new EvaluationDocument.ComponentEvaluation("api", "components/api", List.of()))))));

        String grading = gradingOf(SpringBootBugFixSeed.commands(MAIN, tests));

        assertThat(grading).contains("suite_to_component").contains("boundary: api").contains("rules: api");
    }

    @Test
    void removesTemplateTestsTheLayoutAlreadyMovedUnderTheComponent() {
        List<WorkspaceFile> tests = List.of(TESTS.get(0), new WorkspaceFile(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java", "// hidden"));

        CommitCommand command = SpringBootBugFixSeed.commands(MAIN, tests).get(1);

        assertThat(command.deletedPaths())
                .containsExactly("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java");
    }

    @Test
    void leavesAModuleWithoutTheGenericExerciseOrAlreadySeededAsItIs() {
        List<WorkspaceFile> custom = MAIN.stream()
                .filter(file -> !file.path().contains("/student/")).toList();
        List<WorkspaceFile> seeded = new ArrayList<>(MAIN);
        seeded.add(new WorkspaceFile(SpringBootBugFixSeed.CALCULATOR, "class ShippingCalculator {}"));

        assertThat(SpringBootBugFixSeed.commands(custom, TESTS)).isEmpty();
        assertThat(SpringBootBugFixSeed.commands(seeded, TESTS)).isEmpty();
        assertThat(SpringBootBugFixSeed.commands(null, null)).isEmpty();
    }

    @Test
    void aRetryAfterTheMainCommitWritesTheTestsCommitAlone() {
        List<CommitCommand> first = SpringBootBugFixSeed.commands(MAIN, TESTS);
        // The main commit landed and the tests commit failed: the seeded exercise next to the tests of the generic one.
        List<WorkspaceFile> seededMain = applied(MAIN, first.get(0));

        List<CommitCommand> retry = SpringBootBugFixSeed.commands(seededMain, TESTS);

        assertThat(retry).containsExactly(first.get(1));
        assertThat(retry.get(0).branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
    }

    @Test
    void aRetryAlsoCompletesATestsBranchThatHoldsOnlyOneOfTheSeededTests() {
        List<CommitCommand> first = SpringBootBugFixSeed.commands(MAIN, TESTS);
        List<WorkspaceFile> seededMain = applied(MAIN, first.get(0));
        List<WorkspaceFile> halfTests = new ArrayList<>(TESTS);
        halfTests.add(first.get(1).files().get(0));

        List<CommitCommand> retry = SpringBootBugFixSeed.commands(seededMain, halfTests);

        assertThat(retry).hasSize(1);
        assertThat(retry.get(0).files()).extracting(WorkspaceFile::path).contains(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java",
                "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java");
    }

    @Test
    void nothingIsLeftToWriteOnceBothBranchesAreSeeded() {
        List<CommitCommand> first = SpringBootBugFixSeed.commands(MAIN, TESTS);

        assertThat(SpringBootBugFixSeed.commands(applied(MAIN, first.get(0)), applied(TESTS, first.get(1))))
                .isEmpty();
    }

    @Test
    void aModuleThatHoldsTheCalculatorButNotTheSeededVisibleTestIsNotCompleted() {
        List<WorkspaceFile> custom = new ArrayList<>(MAIN.stream()
                .filter(file -> !file.path().contains("/student/")).toList());
        custom.add(new WorkspaceFile(SpringBootBugFixSeed.CALCULATOR, "class ShippingCalculator {}"));

        assertThat(SpringBootBugFixSeed.commands(custom, TESTS)).isEmpty();
    }

    /** The tests branch of a Spring Boot stack challenge with a frontend: its evaluation selects the backend only. */
    private static List<WorkspaceFile> testsWithBackendEvaluation() {
        List<WorkspaceFile> tests = new ArrayList<>(TESTS);
        tests.add(new WorkspaceFile(EvaluationDocument.PATH, EvaluationDocumentWriter.write(new EvaluationDocument(
                CompositionDocument.VERSION, List.of("api"),
                List.of(new EvaluationDocument.ComponentEvaluation("api", "components/api", List.of()))))));
        return tests;
    }

    private static String contentOf(CommitCommand command, String path) {
        return command.files().stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content)
                .findFirst().orElseThrow();
    }

    @Test
    void aGradedScriptFrontendAddsItsHiddenTestItsEvaluationAndItsSuite() {
        for (FrontendKind kind : List.of(FrontendKind.JAVASCRIPT, FrontendKind.TYPESCRIPT)) {
            String extension = kind == FrontendKind.TYPESCRIPT ? "ts" : "js";
            String frontendTest = "tests/components/web/tests/hidden/bug-fix.test." + extension;

            List<CommitCommand> commands = SpringBootBugFixSeed.commands(MAIN, testsWithBackendEvaluation(), kind);

            assertThat(commands).as(extension).hasSize(2);
            CommitCommand tests = commands.get(1);
            assertThat(tests.files()).extracting(WorkspaceFile::path).containsExactly(
                    "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java",
                    "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java", frontendTest,
                    EvaluationDocument.PATH, "tests/grading.yml");
            assertThat(contentOf(tests, frontendTest)).contains("import { describe, expect, it } from 'vitest';");
            assertThat(commands.get(0)).isEqualTo(SpringBootBugFixSeed.commands(MAIN, TESTS).get(0));
        }
    }

    @Test
    void theEvaluationSelectsTheApiAndTheWebComponentsKeepingWhatItHad() {
        List<WorkspaceFile> tests = testsWithBackendEvaluation();

        CommitCommand command = SpringBootBugFixSeed.commands(MAIN, tests, FrontendKind.TYPESCRIPT).get(1);

        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                contentOf(command, EvaluationDocument.PATH).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .document();
        assertThat(evaluation.selectedComponents()).containsExactly("api", "web");
        assertThat(evaluation.components()).extracting(EvaluationDocument.ComponentEvaluation::componentId)
                .containsExactly("api", "web");
        assertThat(evaluation.components().get(0).sourceRoot()).isEqualTo("components/api");
        assertThat(evaluation.components().get(1).sourceRoot()).isEqualTo("frontend");
    }

    @Test
    void theGradingFileSplitsTheHundredPointsAndMapsEverySuiteToItsComponent() {
        CommitCommand command = SpringBootBugFixSeed.commands(MAIN, testsWithBackendEvaluation(),
                FrontendKind.TYPESCRIPT).get(1);

        String grading = contentOf(command, "tests/grading.yml");

        assertThat(grading).startsWith("schemaVersion: 1\nprofile: java21-spring\nlimits:\n  timeoutSec: 120\n")
                .contains("id: boundary", "points: 20", "id: rules", "points: 30", "id: frontend", "points: 50")
                .contains("\"tests/hidden/bug-fix.test.ts\"")
                .doesNotContain("points: 40", "points: 60")
                .contains("suite_to_component").contains("boundary: api").contains("rules: api")
                .contains("frontend: web");
    }

    @Test
    void theSuitesAlwaysAddUpToTheHundredPointsTheSandboxRequires() {
        for (FrontendKind kind : new FrontendKind[] {FrontendKind.NONE, FrontendKind.ANGULAR,
                FrontendKind.JAVASCRIPT, FrontendKind.TYPESCRIPT}) {
            String grading = contentOf(SpringBootBugFixSeed.commands(MAIN, testsWithBackendEvaluation(), kind)
                    .get(1), "tests/grading.yml");

            Matcher points = Pattern.compile("(?m)^\\s+points:\\s*(\\d+)\\s*$").matcher(grading);
            int total = 0;
            int suites = 0;
            while (points.find()) {
                total += Integer.parseInt(points.group(1));
                suites++;
            }
            assertThat(total).as("points of %s", kind).isEqualTo(SpringBootBugFixSeed.TOTAL_POINTS);
            assertThat(suites).as("suites of %s", kind).isEqualTo(GradedFrontendBugFixSeed.grades(kind) ? 3 : 2);
        }
    }

    @Test
    void angularNoneOrNoFrontendLeaveTheOutputExactlyAsItWas() {
        List<WorkspaceFile> tests = testsWithBackendEvaluation();
        List<CommitCommand> baseline = SpringBootBugFixSeed.commands(MAIN, tests);

        assertThat(SpringBootBugFixSeed.commands(MAIN, tests, FrontendKind.ANGULAR)).isEqualTo(baseline);
        assertThat(SpringBootBugFixSeed.commands(MAIN, tests, FrontendKind.NONE)).isEqualTo(baseline);
        assertThat(SpringBootBugFixSeed.commands(MAIN, tests, null)).isEqualTo(baseline);
        assertThat(contentOf(baseline.get(1), "tests/grading.yml")).contains("points: 40", "points: 60")
                .doesNotContain("frontend");
        assertThat(baseline.get(1).files()).extracting(WorkspaceFile::path)
                .doesNotContain(EvaluationDocument.PATH);
    }

    @Test
    void aScriptFrontendWithoutAReadableEvaluationStaysBackendOnly() {
        assertThat(SpringBootBugFixSeed.commands(MAIN, TESTS, FrontendKind.TYPESCRIPT))
                .isEqualTo(SpringBootBugFixSeed.commands(MAIN, TESTS));
    }

    @Test
    void aRetryOfAGradedFrontendCompletesOnlyTheTestsCommitAndThenStops() {
        List<WorkspaceFile> tests = testsWithBackendEvaluation();
        List<CommitCommand> first = SpringBootBugFixSeed.commands(MAIN, tests, FrontendKind.JAVASCRIPT);
        List<WorkspaceFile> seededMain = applied(MAIN, first.get(0));

        assertThat(SpringBootBugFixSeed.commands(seededMain, tests, FrontendKind.JAVASCRIPT))
                .containsExactly(first.get(1));
        // The backend tests landed without the frontend one: the tests commit is still owed.
        List<WorkspaceFile> backendOnly = applied(tests, SpringBootBugFixSeed.commands(MAIN, tests).get(1));
        assertThat(SpringBootBugFixSeed.commands(seededMain, backendOnly, FrontendKind.JAVASCRIPT)).hasSize(1);
        assertThat(SpringBootBugFixSeed.commands(applied(seededMain, first.get(1)), applied(tests, first.get(1)),
                FrontendKind.JAVASCRIPT)).isEmpty();
    }


    /** Main as the stack layout leaves it before the sanitizer runs: the evaluation is still on main. */
    private static List<WorkspaceFile> mainWithBackendEvaluation() {
        List<WorkspaceFile> main = new ArrayList<>(MAIN);
        main.add(backendEvaluation());
        return main;
    }

    private static WorkspaceFile backendEvaluation() {
        return new WorkspaceFile(EvaluationDocument.PATH, EvaluationDocumentWriter.write(new EvaluationDocument(
                CompositionDocument.VERSION, List.of("api"),
                List.of(new EvaluationDocument.ComponentEvaluation("api", "components/api", List.of())))));
    }

    /**
     * Review of PR #659: before the sanitizer the evaluation is on main, and the sanitizer refuses a tests-branch copy
     * with other content, so the evaluation is updated on main and only the map uses it on the tests branch.
     */
    @Test
    void anEvaluationStillOnMainIsUpdatedThereAndTheTestsCommitOnlyMapsWithIt() {
        List<CommitCommand> commands = SpringBootBugFixSeed.commands(mainWithBackendEvaluation(), TESTS,
                FrontendKind.TYPESCRIPT);

        assertThat(commands).hasSize(2);
        EvaluationDocument onMain = CompositionParser.parseEvaluation(contentOf(commands.get(0),
                EvaluationDocument.PATH).getBytes(java.nio.charset.StandardCharsets.UTF_8)).document();
        assertThat(onMain.selectedComponents()).containsExactly("api", "web");
        CommitCommand tests = commands.get(1);
        assertThat(tests.files()).extracting(WorkspaceFile::path).doesNotContain(EvaluationDocument.PATH)
                .contains("tests/components/web/tests/hidden/bug-fix.test.ts");
        assertThat(contentOf(tests, "tests/grading.yml"))
                .endsWith("suite_to_component:\n  boundary: api\n  rules: api\n  frontend: web\n");
    }

    @Test
    void aRetryBeforeTheSanitizerCompletesWhatIsOwedAndThenStops() {
        List<WorkspaceFile> main = mainWithBackendEvaluation();
        List<CommitCommand> first = SpringBootBugFixSeed.commands(main, TESTS, FrontendKind.TYPESCRIPT);
        List<WorkspaceFile> seededMain = applied(main, first.get(0));

        // Cut after the main commit: the tests commit alone is owed, and it is the same one.
        assertThat(SpringBootBugFixSeed.commands(seededMain, TESTS, FrontendKind.TYPESCRIPT))
                .containsExactly(first.get(1));
        assertThat(SpringBootBugFixSeed.commands(seededMain, applied(TESTS, first.get(1)), FrontendKind.TYPESCRIPT))
                .isEmpty();
    }

    @Test
    void aCopyOnEachBranchLeftByACutSanitizationIsUpdatedIdenticallyOnBoth() {
        List<WorkspaceFile> tests = new ArrayList<>(TESTS);
        tests.add(backendEvaluation());

        List<CommitCommand> commands = SpringBootBugFixSeed.commands(mainWithBackendEvaluation(), tests,
                FrontendKind.JAVASCRIPT);

        assertThat(contentOf(commands.get(0), EvaluationDocument.PATH))
                .isEqualTo(contentOf(commands.get(1), EvaluationDocument.PATH)).contains("\"web\"");
        assertThat(SpringBootBugFixSeed.commands(applied(mainWithBackendEvaluation(), commands.get(0)),
                applied(tests, commands.get(1)), FrontendKind.JAVASCRIPT)).isEmpty();
    }

    private static List<WorkspaceFile> applied(List<WorkspaceFile> files, CommitCommand command) {
        List<WorkspaceFile> result = new ArrayList<>(files.stream()
                .filter(file -> !command.deletedPaths().contains(file.path()))
                .filter(file -> command.files().stream().noneMatch(written -> written.path().equals(file.path())))
                .toList());
        result.addAll(command.files());
        return result;
    }

    private static String gradingOf(List<CommitCommand> commands) {
        return commands.get(1).files().stream().filter(file -> "tests/grading.yml".equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElseThrow();
    }
}
