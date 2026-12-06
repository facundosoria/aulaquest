package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.LocalRunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.StubRunnerClient;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers every path of the feedback: static findings, compiler errors, crashes
 * with the student's line, and failed cases named without their expected value.
 * It runs the engine over {@link StubRunnerClient} and {@link LocalRunnerClient},
 * never over the real sandbox.
 */
class FeedbackGeneratorTest {

    private static final String SECRET = "SECRET-EXPECTED-42";

    private static final String MAIN_TEMPLATE = """
            public class Main {

            %s

                public static void main(String[] args) {
                    java.util.Scanner scanner = new java.util.Scanner(System.in);
                    int value = scanner.nextInt();
                    System.out.println(solve(value));
                }
            }
            """;

    private final FeedbackGenerator generator = new FeedbackGenerator();

    private final EvaluationCompletionService completion = new EvaluationCompletionService(
            new QualityAggregator(), generator,
            List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(),
                    new ComplexityEvaluator(), new StyleEvaluator()));

    @Test
    void staticFindingsKeepTheirLineAndMethodAndComeAsWarnings() {
        List<SourceFile> files = List.of(source(method("""
                    static int solve(int value) {
                        int total = 0;
                        for (int i = 0; i < value; i++) {
                            for (int j = 0; j < value; j++) {
                                for (int k = 0; k < value; k++) {
                                    total += 1;
                                }
                            }
                        }
                        return total;
                    }
                """)));

        EngineResult result = completion.pending(new JavaStaticAnalyzer().analyze(files),
                EvaluationProfiles.advanced(), 1);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, result.getStatus());
        FeedbackItem triple = itemOf(result, "TRIPLE_LOOP");
        assertEquals(FeedbackSource.STATIC, triple.source());
        assertEquals("solve", triple.method());
        assertEquals("Main.java", triple.file());
        assertEquals(7, triple.line());
        assertTrue(triple.message().contains("En el método solve(), línea 7"));
        assertEquals(result.getFeedback().size(), result.getFeedbackItems().size());
        assertEquals(FeedbackSource.CASE, result.getFeedbackItems().get(0).source(),
                "the pending notice comes first");
    }

    @Test
    void aCompilerErrorKeepsFileLineAndColumnInSpanish() {
        RunnerResult compiled = new LocalRunnerClient().run(
                List.of(source(method("""
                            static int solve(int value) {
                                int total = 0
                                return total;
                            }
                        """))),
                List.of(), null);

        EngineResult result = completion.complete(null, EvaluationProfiles.advanced(), compiled, 1);

        assertEquals(EngineResultStatus.NO_COMPILE, result.getStatus());
        FeedbackItem error = result.getFeedbackItems().get(0);
        assertEquals(FeedbackSource.COMPILE, error.source());
        assertEquals(FeedbackSeverity.ERROR, error.severity());
        assertEquals("Main.java", error.file());
        assertEquals(4, error.line());
        assertEquals(22, error.column());
        assertEquals("No compila: en Main.java, línea 4, columna 22: falta un punto y coma ';'.", error.message());
    }

    @Test
    void severalCompilerErrorsAreEachReportedAndTranslated() {
        String javacOutput = """
                Main.java:3:9: error: cannot find symbol
                Main.java:7:16: error: incompatible types: int cannot be converted to String
                Main.java:9: error: missing return statement
                """;

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.NO_COMPILE).compilationError(javacOutput).testsTotal(1).build());

        assertEquals(3, items.size());
        assertTrue(items.get(0).message().contains("no se encuentra un nombre"));
        assertTrue(items.get(1).message().contains("int no se puede convertir a String"));
        assertEquals(9, items.get(2).line());
        assertNull(items.get(2).column());
    }

    @Test
    void theSymbolOfACannotFindSymbolErrorIsNamedWhenTheCompilerGivesIt() {
        String javacOutput = "Main.java:3: error: cannot find symbol\n"
                + "        return total;\n"
                + "               ^\n"
                + "  symbol:   variable total\n"
                + "  location: class Main\n";

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.NO_COMPILE).compilationError(javacOutput).testsTotal(1).build());

        assertEquals("No compila: en Main.java, línea 3: no se encuentra la variable 'total'; revisá cómo lo "
                + "escribiste y si falta un import.", items.get(0).message());
    }

    @Test
    void anErrorTextWithoutPositionIsStillReported() {
        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.NO_COMPILE)
                .compilationError("No public static void main(String[]) method was found")
                .testsTotal(1).build());

        assertEquals(1, items.size());
        assertEquals("COMPILE_UNKNOWN", items.get(0).category());
        assertNull(items.get(0).line());
    }

    @Test
    void aCrashPointsAtTheStudentsLineAndNamesTheCase() {
        RunnerResult run = new LocalRunnerClient().run(
                List.of(source(method("""
                            static int solve(int value) {
                                int[] numbers = new int[2];
                                return numbers[value];
                            }
                        """))),
                List.of(crashSuite()),
                null);

        EngineResult result = completion.complete(null, EvaluationProfiles.advanced(), run, 2);

        FeedbackItem crash = itemOf(result, "RUNTIME_EXCEPTION");
        assertEquals(FeedbackSource.RUNTIME, crash.source());
        assertEquals("Main.java", crash.file());
        assertEquals("solve", crash.method());
        assertEquals(5, crash.line());
        assertEquals("casoFueraDelArreglo", crash.caseName());
        assertEquals("Tiró ArrayIndexOutOfBoundsException en la línea 5 (método solve()) al correr "
                + "«casoFueraDelArreglo».", crash.message());
        assertNoSecret(result);
    }

    @Test
    void aWrongAnswerIsNamedByItsCaseAndNeverExplained() {
        RunnerResult run = new LocalRunnerClient().run(
                List.of(source(method("""
                            static int solve(int value) {
                                return value + 1;
                            }
                        """))),
                List.of(wrongAnswerSuite()),
                null);

        EngineResult result = completion.complete(null, EvaluationProfiles.advanced(), run, 2);

        FeedbackItem failed = itemOf(result, "CASE_FAILED");
        assertEquals(FeedbackSource.CASE, failed.source());
        assertEquals("casoUnNumeroGrande", failed.caseName());
        assertEquals("No pasó el caso «casoUnNumeroGrande».", failed.message());
        assertNull(failed.line());
        assertEquals(1, result.getTestsPassed());
        assertNoSecret(result);
    }

    @Test
    void aCaseWithoutDisplayNameFallsBackToItsId() {
        RunnerResult run = RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("case-7").passed(false).failureKind(CaseFailureKind.WRONG_OUTPUT)
                        .build()));

        List<FeedbackItem> items = generator.generateItems(completed(run));

        assertEquals("No pasó el caso «case-7».", items.get(0).message());
    }

    @Test
    void aPartialReportedPassedListDoesNotClaimEveryConfiguredTestPassed() {
        RunnerResult run = RunnerResult.fromSandbox(null,
                List.of(CaseResult.builder().caseId("reported").passed(true).build()), BigDecimal.valueOf(25));

        List<FeedbackItem> items = generator.generateItems(completed(run));

        assertTrue(items.stream().noneMatch(item -> "ALL_CASES_PASSED".equals(item.category())));
    }

    @Test
    void whenEveryCaseFailsOnlyTheFirstOnesAreNamedAndTheRestIsCounted() {
        List<CaseResult> cases = IntStream.rangeClosed(1, 8)
                .mapToObj(index -> CaseResult.builder().caseId("c" + index).displayName("caso " + index)
                        .passed(false).failureKind(CaseFailureKind.WRONG_OUTPUT).build())
                .toList();

        List<FeedbackItem> items = generator.generateItems(completed(RunnerResult.of(null, cases)));

        assertEquals(6, items.size());
        assertEquals("Y 3 casos más no pasaron.", items.get(5).message());
    }

    @Test
    void aTimeoutIsReportedWithItsLineWhenTheRunnerKnowsIt() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1")
                .displayName("caso: entrada grande").passed(false).timedOut(true)
                .failureKind(CaseFailureKind.TIMEOUT).errorFile("Main.java").errorMethod("solve").errorLine(12)
                .build()));

        List<FeedbackItem> items = generator.generateItems(completed(run));

        assertEquals("TIMEOUT", items.get(0).category());
        assertEquals(12, items.get(0).line());
        assertTrue(items.get(0).message().startsWith("Se pasó del tiempo límite cerca de la línea 12 (método solve())"));
    }

    @Test
    void whenEverythingPassesTheStudentIsToldSo() {
        RunnerResult run = RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("c1").passed(true).build(),
                CaseResult.builder().caseId("c2").passed(true).build()));

        List<FeedbackItem> items = generator.generateItems(completed(run));

        assertEquals(1, items.size());
        assertEquals("¡Pasaste los 2 casos de prueba!", items.get(0).message());
        assertEquals(FeedbackSeverity.INFO, items.get(0).severity());
    }

    @Test
    void errorsComeBeforeWarningsAndWarningsBeforeSuggestions() {
        StaticAnalysisReport report = new JavaStaticAnalyzer().analyze(List.of(source(method("""
                    static int solve(int value) {
                        int tmp = 0;
                        if (value > 0) {
                            if (value > 1) {
                                if (value > 2) {
                                    tmp = value;
                                }
                            }
                        }
                        return tmp;
                    }
                """))));
        RunnerResult run = RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("c1").displayName("caso: tres").passed(false)
                        .failureKind(CaseFailureKind.WRONG_OUTPUT).build()));

        EngineResult result = completion.complete(report, EvaluationProfiles.advanced(), run, 1);

        List<FeedbackSeverity> severities = result.getFeedbackItems().stream().map(FeedbackItem::severity).toList();
        assertEquals(FeedbackSeverity.ERROR, severities.get(0));
        assertTrue(severities.indexOf(FeedbackSeverity.WARNING) < severities.indexOf(FeedbackSeverity.INFO));
        assertEquals(severities.stream().sorted().toList(), severities);
    }

    @Test
    void aStubbedSandboxThatIsDownLeavesThePendingNoticeAndNothingElseAboutCases() {
        EngineResult result = completion.pending(null, EvaluationProfiles.advanced(), 2);

        assertEquals(1, result.getFeedbackItems().size());
        assertEquals("PENDING_SANDBOX", result.getFeedbackItems().get(0).category());
    }

    @Test
    void anEnvironmentErrorIsNotTheStudentsFault() {
        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.ERROR).testsTotal(0).build());

        assertEquals(1, items.size());
        assertTrue(items.get(0).message().contains("No es tu culpa"));
    }

    @Test
    void theStubRunnerOutcomeFlowsIntoTheFeedback() {
        RunnerResult stubbed = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1")
                .displayName("caso: vacío").passed(false).failureKind(CaseFailureKind.EXCEPTION)
                .exceptionType("NullPointerException").errorFile("Main.java").errorMethod("solve").errorLine(9)
                .build()));
        RunnerResult run = StubRunnerClient.returning(stubbed).run(List.of(), List.of(), null);

        List<FeedbackItem> items = generator.generateItems(completed(run));

        assertEquals("Tiró NullPointerException en la línea 9 (método solve()) al correr «caso: vacío».",
                items.get(0).message());
        assertFalse(items.get(0).message().contains("expected"));
    }

    private FeedbackInput completed(RunnerResult run) {
        return FeedbackInput.builder().status(EngineResultStatus.COMPLETED).runnerResult(run)
                .dimensionResults(List.of(DimensionResult.builder()
                        .dimensionType(DimensionType.CORRECTNESS)
                        .state(DimensionState.COMPLETED)
                        .subScore(run.getCorrectnessScore() == null
                                ? java.math.BigDecimal.valueOf(run.totalCount() == 0 ? 0
                                        : 100.0 * run.passedCount() / run.totalCount())
                                : run.getCorrectnessScore()).build()))
                .testsPassed((int) run.passedCount()).testsTotal(run.totalCount()).build();
    }

    @Test
    void staticFindingsAreIndependentOfScoreAndSurviveBlockedStates() {
        FeedbackItem finding = FeedbackItem.general(FeedbackSource.STATIC, "OBSERVED", FeedbackSeverity.WARNING,
                DimensionType.STYLE, "Observed code property");
        var report = StaticAnalysisReport.builder().styleIssues(List.of(finding)).build();
        for (int score : List.of(10, 100)) {
            RunnerResult run = RunnerResult.fromSandbox(null, List.of(CaseResult.builder().caseId("public")
                    .passed(true).build()), java.math.BigDecimal.valueOf(score));
            assertFalse(run.isPerformanceApplicable());
            var input = FeedbackInput.builder().status(EngineResultStatus.COMPLETED).runnerResult(run)
                    .dimensionResults(completed(run).getDimensionResults()).staticReport(report).build();
            assertTrue(generator.generateItems(input).contains(finding));
        }
        for (EngineResultStatus state : List.of(EngineResultStatus.NO_COMPILE, EngineResultStatus.ERROR,
                EngineResultStatus.PARTIAL_PENDING)) {
            assertTrue(generator.generateItems(FeedbackInput.builder().status(state).staticReport(report).build())
                    .contains(finding));
        }
    }

    @Test
    void aSuiteThatHidesItsTestsKeepsTheirNamesOutOfTheFeedback() {
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(
                CaseResult.builder().caseId("bordes#negativos").passed(false)
                        .failureKind(ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind.WRONG_OUTPUT)
                        .displayName("caso: negativos").suite("bordes")
                        .visibility(ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility.SCORE).build(),
                CaseResult.builder().caseId("basicos#suma").passed(false)
                        .failureKind(ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind.WRONG_OUTPUT)
                        .displayName("caso: suma").suite("basicos")
                        .visibility(ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility.TESTS).build()),
                java.math.BigDecimal.ZERO);

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(run)
                .dimensionResults(completed(run).getDimensionResults()).build());

        assertTrue(items.stream().anyMatch(item -> item.message().contains("caso: suma")));
        assertFalse(items.stream().anyMatch(item -> item.message().contains("caso: negativos")));
        assertFalse(items.stream().anyMatch(item -> "caso: negativos".equals(item.caseName())));
    }

    @Test
    void aHiddenSuiteKeepsItsCaseOutOfTheRuntimeHintsToo() {
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(
                CaseResult.builder().caseId("bordes#boom").passed(false)
                        .failureKind(ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind.EXCEPTION)
                        .exceptionType("ArithmeticException").errorFile("Main.java").errorMethod("dividir")
                        .errorLine(7).displayName("caso: division").suite("bordes")
                        .visibility(ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility.STATUS).build()),
                java.math.BigDecimal.ZERO);

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(run)
                .dimensionResults(completed(run).getDimensionResults()).build());

        assertFalse(items.stream().anyMatch(item -> item.message().contains("caso: division")));
        assertFalse(items.stream().anyMatch(item -> "caso: division".equals(item.caseName())));
    }

    @Test
    void detailLimitDeclaresOmissionsRatherThanSilentlyTruncatingStaticFindings() {
        List<FeedbackItem> findings = IntStream.range(0, 205).mapToObj(index ->
                FeedbackItem.general(FeedbackSource.STATIC, "OBSERVED", FeedbackSeverity.WARNING,
                        DimensionType.STYLE, "Observation " + index)).toList();
        var items = generator.generateItems(FeedbackInput.builder().status(EngineResultStatus.PARTIAL_PENDING)
                .staticReport(StaticAnalysisReport.builder().styleIssues(findings).build()).build());
        assertEquals(201, items.size());
        assertEquals("DETAIL_OMITTED", items.get(200).category());
        assertTrue(items.get(200).message().contains("6"));
        assertTrue(items.stream().anyMatch(item -> item.source() == FeedbackSource.STATIC));
        assertEquals("PENDING_SANDBOX", items.get(0).category());
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("public").passed(true).build()));
        var completedItems = generator.generateItems(FeedbackInput.builder().status(EngineResultStatus.COMPLETED)
                .runnerResult(run).dimensionResults(completed(run).getDimensionResults())
                .staticReport(StaticAnalysisReport.builder().styleIssues(findings).build()).build());
        assertTrue(completedItems.stream().anyMatch(item -> item.source() == FeedbackSource.CASE));
        assertTrue(completedItems.stream().anyMatch(item -> item.source() == FeedbackSource.STATIC));
    }

    @Test
    void reportedSuccessDoesNotClaimWeightedSuccess() {
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(CaseResult.builder().caseId("observed")
                .passed(true).build()), java.math.BigDecimal.TEN);
        List<FeedbackItem> items = generator.generateItems(completed(run));
        assertEquals("REPORTED_CASES_PASSED", items.get(0).category());
        assertTrue(items.get(0).message().contains("10/100"));
        assertFalse(items.stream().anyMatch(item -> "ALL_CASES_PASSED".equals(item.category())));
        EngineResult result = completion.complete(null, EvaluationProfiles.advanced(), run, 1);
        assertEquals("NOT_PASSED", result.getVerdict().name());
        assertEquals(DimensionState.NOT_APPLICABLE,
                result.getDimensionResults().stream().filter(dimension -> dimension.getDimensionType()
                        == DimensionType.PERFORMANCE)
                        .findFirst().orElseThrow().getState());
        assertEquals(0, result.getDimensionResults().stream()
                .filter(dimension -> dimension.getDimensionType()
                        == DimensionType.CORRECTNESS)
                .findFirst().orElseThrow().getSubScore().compareTo(java.math.BigDecimal.TEN));
    }

    @Test
    void weightedSuccessDoesNotHideObservedFailure() {
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(CaseResult.builder().caseId("observed")
                .passed(false).failureKind(CaseFailureKind.WRONG_OUTPUT).build()), java.math.BigDecimal.valueOf(100));
        List<FeedbackItem> items = generator.generateItems(completed(run));
        assertTrue(items.stream().anyMatch(item -> "RESULT_EVIDENCE_MISMATCH".equals(item.category())));
        assertTrue(items.stream().anyMatch(item -> "CASE_FAILED".equals(item.category())));
        assertFalse(items.stream().anyMatch(item -> "ALL_CASES_PASSED".equals(item.category())));
    }

    @Test
    void moreLocatedCompilerErrorsThanTheLimitAreTruncatedAndDeclared() {
        StringBuilder javacOutput = new StringBuilder();
        for (int line = 1; line <= 7; line++) {
            javacOutput.append("Main.java:").append(line).append(":1: error: unexpected token\n");
        }

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.NO_COMPILE).compilationError(javacOutput.toString()).testsTotal(1).build());

        assertEquals(6, items.size());
        assertEquals("DETAIL_OMITTED", items.get(5).category());
        assertTrue(items.get(5).message().contains("2"));
        assertEquals(FeedbackSource.COMPILE, items.get(0).source());
    }

    @Test
    void aCompletedEvaluationWithoutARunnerResultProducesNoCaseFeedback() {
        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(null)
                .dimensionResults(List.of(DimensionResult.builder()
                        .dimensionType(DimensionType.CORRECTNESS)
                        .state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(100)).build()))
                .testsTotal(2).build());

        assertTrue(items.isEmpty());
    }

    @Test
    void crashesWithTheSameLocationAreGroupedAndCountTheNames() {
        List<CaseResult> cases = IntStream.rangeClosed(1, 4).mapToObj(index ->
                CaseResult.builder().caseId("c" + index).displayName("caso " + index).passed(false)
                        .failureKind(CaseFailureKind.EXCEPTION).exceptionType("NullPointerException")
                        .errorFile("Main.java").errorMethod("solve").errorLine(9).build()).toList();

        List<FeedbackItem> items = generator.generateItems(completed(RunnerResult.of(null, cases)));

        FeedbackItem crash = items.stream().filter(item -> "RUNTIME_EXCEPTION".equals(item.category()))
                .findFirst().orElseThrow();
        assertNull(crash.caseName());
        assertTrue(crash.message().contains("«caso 1»"));
        assertTrue(crash.message().contains("y 1 más"));
        assertEquals(1, items.stream().filter(item -> "RUNTIME_EXCEPTION".equals(item.category())).count());
    }

    @Test
    void aCrashWithoutAKnownMethodStillPointsAtTheLine() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1").displayName("caso")
                .passed(false).failureKind(CaseFailureKind.EXCEPTION).exceptionType("RuntimeException")
                .errorFile("Main.java").errorLine(4).build()));

        FeedbackItem crash = generator.generateItems(completed(run)).get(0);

        assertNull(crash.method());
        assertTrue(crash.message().contains("en la línea 4"));
        assertFalse(crash.message().contains("método"));
    }

    @Test
    void aPerformanceScoreBelowTheMaximumIsReportedAsAWarning() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1").passed(true)
                .executionTimeMs(50).build()));
        List<DimensionResult> dimensions = List.of(
                DimensionResult.builder()
                        .dimensionType(DimensionType.PERFORMANCE)
                        .state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(50)).build());

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(run).dimensionResults(dimensions)
                .testsTotal(1).build());

        FeedbackItem performance = items.stream().filter(item -> "PERFORMANCE".equals(item.category()))
                .findFirst().orElseThrow();
        assertEquals(FeedbackSeverity.WARNING, performance.severity());
        assertEquals(DimensionType.PERFORMANCE, performance.dimension());
        assertTrue(performance.message().contains("50/100"));
    }

    @Test
    void aStyleScoreBelowTheMaximumExplainsThePointsItTookOffTheGrade() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1").passed(true).build()));
        List<DimensionResult> dimensions = List.of(
                DimensionResult.builder().dimensionType(DimensionType.CORRECTNESS).state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(100)).weight(BigDecimal.valueOf(80)).build(),
                DimensionResult.builder().dimensionType(DimensionType.STYLE).state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(65)).weight(BigDecimal.valueOf(20)).build());

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(run).dimensionResults(dimensions)
                .testsTotal(1).build());

        FeedbackItem deduction = items.stream().filter(item -> "STYLE_DEDUCTION".equals(item.category()))
                .findFirst().orElseThrow();
        assertEquals(FeedbackSeverity.INFO, deduction.severity());
        assertEquals(FeedbackSource.CASE, deduction.source());
        assertNull(deduction.line());
        assertNull(deduction.method());
        assertEquals(DimensionType.STYLE, deduction.dimension());
        assertTrue(deduction.message().contains("65/100"));
        assertTrue(deduction.message().contains("20%"));
        assertTrue(deduction.message().contains("7 puntos"));
        assertTrue(items.stream().anyMatch(item -> "ALL_CASES_PASSED".equals(item.category())));
    }

    @Test
    void aPerfectOrUnweightedStyleScoreAddsNoDeductionNote() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1").passed(true).build()));
        List<DimensionResult> perfect = List.of(DimensionResult.builder().dimensionType(DimensionType.STYLE)
                .state(DimensionState.COMPLETED).subScore(BigDecimal.valueOf(100)).weight(BigDecimal.valueOf(20))
                .build());
        List<DimensionResult> unweighted = List.of(DimensionResult.builder().dimensionType(DimensionType.STYLE)
                .state(DimensionState.COMPLETED).subScore(BigDecimal.valueOf(65)).weight(BigDecimal.ZERO).build());

        for (List<DimensionResult> dimensions : List.of(perfect, unweighted)) {
            List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                    .status(EngineResultStatus.COMPLETED).runnerResult(run).dimensionResults(dimensions)
                    .testsTotal(1).build());
            assertTrue(items.stream().noneMatch(item -> "STYLE_DEDUCTION".equals(item.category())));
        }
    }

    @Test
    void correctnessUnderTheMinimumExplainsWhyStyleAddsNothing() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1").passed(false).build()));
        List<DimensionResult> dimensions = List.of(
                DimensionResult.builder().dimensionType(DimensionType.CORRECTNESS).state(DimensionState.COMPLETED)
                        .subScore(new BigDecimal("37.5")).weight(BigDecimal.valueOf(80)).build(),
                DimensionResult.builder().dimensionType(DimensionType.STYLE).state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(100)).weight(BigDecimal.valueOf(20)).build());

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(run).dimensionResults(dimensions)
                .correctnessCapped(true).correctnessMinimum(BigDecimal.valueOf(50)).testsTotal(1).build());

        FeedbackItem gate = items.stream().filter(item -> "CORRECTNESS_GATE".equals(item.category()))
                .findFirst().orElseThrow();
        assertTrue(gate.message().contains("37.5/100"));
        assertTrue(gate.message().contains("mínimo de 50/100"));
        assertTrue(items.stream().noneMatch(item -> "STYLE_DEDUCTION".equals(item.category())));
    }

    @Test
    void aCappedCorrectnessNeverClaimsTheStyleDeductionTookPointsOffTheGrade() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1").passed(false).build()));
        List<DimensionResult> dimensions = List.of(
                DimensionResult.builder().dimensionType(DimensionType.CORRECTNESS).state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(40)).weight(BigDecimal.valueOf(80)).build(),
                DimensionResult.builder().dimensionType(DimensionType.STYLE).state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(65)).weight(BigDecimal.valueOf(20)).build());

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(run).dimensionResults(dimensions)
                .correctnessCapped(true).correctnessMinimum(BigDecimal.valueOf(50)).testsTotal(1).build());

        assertTrue(items.stream().noneMatch(item -> "STYLE_DEDUCTION".equals(item.category())));
        assertTrue(items.stream().anyMatch(item -> "CORRECTNESS_GATE".equals(item.category())));
    }

    @Test
    void dimensionsWithoutCorrectnessDoNotClaimEveryCasePassed() {
        RunnerResult run = RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("c1").passed(true).build(),
                CaseResult.builder().caseId("c2").passed(true).build()));
        List<DimensionResult> dimensions = List.of(
                DimensionResult.builder()
                        .dimensionType(DimensionType.COMPLEXITY)
                        .state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(90)).build());

        List<FeedbackItem> items = generator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED).runnerResult(run).dimensionResults(dimensions)
                .testsTotal(2).build());

        assertFalse(items.stream().anyMatch(item -> "ALL_CASES_PASSED".equals(item.category())));
    }

    private FeedbackItem itemOf(EngineResult result, String category) {
        return result.getFeedbackItems().stream()
                .filter(item -> category.equals(item.category()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no " + category + " in " + result.getFeedback()));
    }

    private void assertNoSecret(EngineResult result) {
        assertFalse(result.getFeedback().toString().contains(SECRET));
        assertFalse(result.getFeedbackItems().toString().contains(SECRET));
    }

    private SourceFile source(String content) {
        return SourceFile.builder().path("Main.java").content(content).build();
    }

    private String method(String solve) {
        return MAIN_TEMPLATE.formatted(solve);
    }

    private FileContent crashSuite() {
        return suite("""
                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.DisplayName;
                import org.junit.jupiter.api.Test;

                class SolveTest {

                    @Test
                    @DisplayName("caso: dentro del arreglo")
                    void casoDentroDelArreglo() {
                        assertEquals(0, Main.solve(1));
                    }

                    @Test
                    @DisplayName("casoFueraDelArreglo")
                    void casoFueraDelArreglo() {
                        assertEquals(0, Main.solve(5));
                    }
                }
                """);
    }

    private FileContent wrongAnswerSuite() {
        return suite("""
                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.DisplayName;
                import org.junit.jupiter.api.Test;

                class SolveTest {

                    @Test
                    @DisplayName("caso: el cero")
                    void casoElCero() {
                        assertEquals(1, Main.solve(0));
                    }

                    @Test
                    @DisplayName("casoUnNumeroGrande")
                    void casoUnNumeroGrande() {
                        assertEquals("SECRET-EXPECTED-42", String.valueOf(Main.solve(100)));
                    }
                }
                """);
    }

    private FileContent suite(String content) {
        return FileContent.builder().path("src/test/java/SolveTest.java").content(content).build();
    }
}
