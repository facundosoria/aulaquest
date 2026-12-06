package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A bug-fixing draft read with the C# layout: the library in {@code src/Exercise/}, the visible MSTest project in
 * {@code visible/}, the private one in {@code tests/hidden/}, as the base template of the language ships them. A .NET
 * runner names a case by the qualified class, so the private suites are read from the namespace of each source.
 */
class DraftSnapshotCSharpTest {

    private static final DraftLayout CS = DraftLayout.forLanguage(ProgrammingLanguage.CSHARP).orElseThrow();

    private static final String VISIBLE_CODE = """
            namespace Exercise.Visible;

            [TestClass]
            public class AdditionTests
            {
                [TestMethod]
                public void AddsTwoPositiveOperands() => Assert.AreEqual(5, Solution.Add(2, 3));
            }
            """;

    private static final String HIDDEN_CODE = """
            namespace Exercise.Hidden
            {
                [TestClass]
                public class AdditionTests
                {
                    [TestMethod]
                    public void AddsNegativeOperands() => Assert.AreEqual(-5, Solution.Add(-2, -3));
                }
            }
            """;

    private static final WorkspaceFile SOLUTION = new WorkspaceFile("src/Exercise/Solution.cs", "class Solution {}");
    private static final WorkspaceFile EXERCISE_PROJECT = new WorkspaceFile("src/Exercise/Exercise.csproj", "<Project/>");
    private static final WorkspaceFile EXERCISE_LOCK = new WorkspaceFile("src/Exercise/packages.lock.json", "{}");
    private static final WorkspaceFile GLOBAL = new WorkspaceFile("global.json", "{}");
    private static final WorkspaceFile NUGET = new WorkspaceFile("NuGet.Config", "<configuration/>");
    private static final WorkspaceFile README = new WorkspaceFile("README.md", "# Exercise");
    private static final WorkspaceFile VISIBLE_PROJECT = new WorkspaceFile("visible/VisibleTests.csproj", "<Project/>");
    private static final WorkspaceFile VISIBLE = new WorkspaceFile("visible/AdditionTests.cs", VISIBLE_CODE);
    private static final WorkspaceFile HIDDEN_PROJECT = new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>");
    private static final WorkspaceFile HIDDEN = new WorkspaceFile("tests/hidden/AdditionTests.cs", HIDDEN_CODE);
    private static final WorkspaceFile REFERENCE = new WorkspaceFile("tests/reference/Solution.cs", "class Solution {}");
    private static final WorkspaceFile GRADING = new WorkspaceFile("tests/grading.yml", "profile: dotnet10-mstest");

    private static DraftSnapshot draft(WorkspaceFile... files) {
        return DraftSnapshot.of(CS, List.of(files));
    }

    private static DraftSnapshot complete() {
        return draft(SOLUTION, EXERCISE_PROJECT, EXERCISE_LOCK, GLOBAL, NUGET, README, VISIBLE_PROJECT, VISIBLE,
                HIDDEN_PROJECT, HIDDEN, REFERENCE, GRADING);
    }

    @Test
    void bugFixingReadsTheCSharpLayout() {
        assertThat(DraftLayout.forLanguage(ProgrammingLanguage.CSHARP)).isPresent();
        assertThat(CS.sourceLabel()).isEqualTo("C#");
        assertThat(CS.privateRoot()).isEqualTo("tests/hidden/");
        assertThat(CS.publicRoot()).isEqualTo("visible/");
        assertThat(DraftLayout.forLanguage(ProgrammingLanguage.SQL)).isEmpty();
    }

    @Test
    void splitsADraftByTheRolesOfTheCSharpTemplate() {
        DraftSnapshot draft = complete();

        assertThat(draft.production()).containsExactly(SOLUTION, EXERCISE_PROJECT, EXERCISE_LOCK, GLOBAL, NUGET,
                README);
        assertThat(draft.visibleTests()).containsExactly(VISIBLE_PROJECT, VISIBLE);
        assertThat(draft.privateTests()).containsExactly(HIDDEN_PROJECT, HIDDEN, REFERENCE, GRADING);
        assertThat(draft.problems()).isEmpty();
        assertThat(draft.misplacedTests()).isEmpty();
    }

    @Test
    void namesAPrivateSuiteByTheQualifiedClassTheRunnerReports() {
        assertThat(complete().privateClasses()).containsExactly("Exercise.Hidden.AdditionTests");
    }

    @Test
    void readsBothNamespaceShapes() {
        WorkspaceFile block = new WorkspaceFile("tests/hidden/BlockTests.cs",
                "namespace Exercise.Hidden { public class BlockTests {} }");
        WorkspaceFile fileScoped = new WorkspaceFile("tests/hidden/ScopedTests.cs",
                "namespace Exercise.Hidden;\npublic class ScopedTests {}");

        assertThat(draft(SOLUTION, block, fileScoped, GRADING).privateClasses())
                .containsExactly("Exercise.Hidden.BlockTests", "Exercise.Hidden.ScopedTests");
    }

    @Test
    void doesNotCountTheReferenceSolutionTheProjectOrTheGradingFileAsAPrivateTest() {
        DraftSnapshot draft = draft(SOLUTION, VISIBLE, HIDDEN_PROJECT, REFERENCE, GRADING);

        assertThat(draft.privateClasses()).isEmpty();
        assertThat(draft.problems()).contains("tests/hidden/ (at least one private test)");
    }

    @Test
    void aPrivateSourceThatDeclaresNoClassIsNotAPrivateTest() {
        WorkspaceFile commented = new WorkspaceFile("tests/hidden/Gone.cs",
                "namespace Exercise.Hidden;\n// public class Gone {}\n/* class AlsoGone {} */");

        assertThat(draft(SOLUTION, commented, GRADING).privateClasses()).isEmpty();
    }

    @Test
    void theProjectDescriptorAndTheLocksNeverSatisfyTheProductionSource() {
        DraftSnapshot draft = draft(EXERCISE_PROJECT, EXERCISE_LOCK, GLOBAL, NUGET, README, VISIBLE_PROJECT, HIDDEN,
                GRADING);

        assertThat(draft.problems()).containsExactly("at least one production C# source");
    }

    @Test
    void namesWhatACSharpDraftStillLacks() {
        assertThat(draft(VISIBLE).problems()).containsExactlyInAnyOrder(
                "at least one production C# source", "tests/hidden/ (at least one private test)",
                "tests/grading.yml");
    }

    @Test
    void refusesATestSourceOutsideTheTestFolders() {
        WorkspaceFile stray = new WorkspaceFile("src/Exercise/ExtraTests.cs", "public class ExtraTests {}");

        DraftSnapshot draft = draft(SOLUTION, stray, HIDDEN, GRADING);

        assertThat(draft.problems()).contains("test source outside visible: src/Exercise/ExtraTests.cs");
        assertThat(draft.misplacedTests()).containsExactly("src/Exercise/ExtraTests.cs");
    }

    @Test
    void alwaysRefusesAPathThatClimbsOutOfTheFolderItStartsIn() {
        WorkspaceFile viaHidden = new WorkspaceFile("tests/hidden/../../src/Exercise/EscapeTests.cs", "x");

        assertThat(draft(SOLUTION, HIDDEN, viaHidden, GRADING).misplacedTests())
                .containsExactly("tests/hidden/../../src/Exercise/EscapeTests.cs");
    }

    @Test
    void refusesParameterizedCasesBecauseTheyShareOneIdentifier() {
        String dataRows = HIDDEN_CODE.replace("[TestMethod]", "[DataTestMethod]\n[DataRow(1, 2)]\n[DataRow(3, 4)]");
        WorkspaceFile parameterized = new WorkspaceFile("tests/hidden/AdditionTests.cs", dataRows);
        WorkspaceFile visibleRows = new WorkspaceFile("visible/AdditionTests.cs",
                VISIBLE_CODE.replace("[TestMethod]", "[TestMethod]\n[DynamicData(nameof(Rows))]"));

        assertThat(draft(SOLUTION, VISIBLE, parameterized, GRADING).problems()).containsExactly(
                "parameterized MSTest cases are not supported in bug fixing yet: tests/hidden/AdditionTests.cs");
        assertThat(draft(SOLUTION, visibleRows, HIDDEN, GRADING).problems()).containsExactly(
                "parameterized MSTest cases are not supported in bug fixing yet: visible/AdditionTests.cs");
    }

    @Test
    void aCommentThatMentionsADataRowIsNotAParameterizedCase() {
        WorkspaceFile commented = new WorkspaceFile("tests/hidden/AdditionTests.cs",
                HIDDEN_CODE.replace("[TestMethod]", "// [DataRow(1, 2)] would repeat this case\n[TestMethod]"));

        assertThat(draft(SOLUTION, commented, GRADING).problems()).isEmpty();
    }

    @Test
    void theSameClassNameInTheVisibleNamespaceIsNotAPrivateCase() {
        List<String> privateClasses = complete().privateClasses();

        assertThat(DraftSnapshot.isPrivateCase("Exercise.Hidden.AdditionTests#AddsNegativeOperands", privateClasses))
                .isTrue();
        assertThat(DraftSnapshot.isPrivateCase("Exercise.Visible.AdditionTests#AddsTwoPositiveOperands",
                privateClasses)).isFalse();
    }

    @Test
    void keepsTheOtherLanguagesNamingTheirSuites() {
        DraftLayout java = DraftLayout.of(JavaProjectLayout.INSTANCE);
        DraftLayout typeScript = DraftLayout.of(TypeScriptProjectLayout.INSTANCE);

        assertThat(java.privateSuiteNames("tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java", "class X {}"))
                .containsExactly("ar.edu.utn.hidden.MainHiddenTest");
        assertThat(typeScript.privateSuiteNames("tests/hidden/index.test.ts", "it('a', () => {});"))
                .containsExactly("hidden/index.test.ts");
        assertThat(java.unsupportedTestSource("src/test/java/a/B.java", "[DataRow(1)]")).isEmpty();
        assertThat(typeScript.unsupportedTestSource("visible/index.test.ts", "[DataRow(1)]")).isEmpty();
    }

    /**
     * The verdict over the shape of a result that Sandbox is expected to return for .NET (the normalized body of
     * {@code csharp-toolchain-contract.md}: suite, qualified class and method). It is not a captured report: K0 still
     * has to confirm the identifiers the deployed runner uses, and this test is the one to replace with that capture.
     */
    private static BaselineOutcome outcome(String hiddenStatus) {
        SandboxGradingJobPayload body = SandboxGradingJobPayload.builder().executionId("exec-1").status("COMPLETED")
                .compilation(new SandboxGradingJobPayload.CompilationPayload("OK"))
                .score(new SandboxGradingJobPayload.ScorePayload(java.math.BigDecimal.ZERO,
                        java.math.BigDecimal.valueOf(100)))
                .suites(List.of(suite("visible"), suite("hidden")))
                .tests(List.of(
                        test("visible", "Exercise.Visible.AdditionTests", "AddsTwoPositiveOperands", "PASSED"),
                        test("hidden", "Exercise.Hidden.AdditionTests", "AddsNegativeOperands", hiddenStatus)))
                .build();
        return BaselineOutcome.of(new SandboxResultAdapter().toResultGradingJob("exec-1", body).getRunnerResult());
    }

    private static SandboxGradingJobPayload.SuitePayload suite(String id) {
        return SandboxGradingJobPayload.SuitePayload.builder().id(id).status("COMPLETED")
                .visibility(id.equals("hidden") ? "score" : "tests").build();
    }

    private static SandboxGradingJobPayload.TestPayload test(String suite, String className, String method,
            String status) {
        return SandboxGradingJobPayload.TestPayload.builder().suite(suite).className(className).methodName(method)
                .status(status).build();
    }

    @Test
    void aFailingPrivateTestMakesTheDraftReady() {
        BaselineOutcome starter = outcome("FAILED");

        BaselineOutcome verdict = DraftPreviewVerdict.apply(starter, complete().privateClasses());

        assertThat(starter.failingTests()).containsExactly("Exercise.Hidden.AdditionTests#AddsNegativeOperands");
        assertThat(verdict.status()).isEqualTo(BaselineStatus.READY);
    }

    @Test
    void whenEveryPrivateTestPassesThereIsNoBugToFix() {
        BaselineOutcome fixed = outcome("PASSED");

        BaselineOutcome verdict = DraftPreviewVerdict.apply(fixed, complete().privateClasses());

        assertThat(verdict.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(verdict.reason()).isEqualTo(BaselineOutcome.NO_FAILING_TEST);
    }

    @Test
    void aDraftWithoutPrivateTestsCannotBeJudged() {
        BaselineOutcome verdict = DraftPreviewVerdict.apply(outcome("FAILED"), List.of());

        assertThat(verdict.status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(CSharpProjectLayout.INSTANCE.projectDescriptor()).isEqualTo("src/Exercise/Exercise.csproj");
    }
}
