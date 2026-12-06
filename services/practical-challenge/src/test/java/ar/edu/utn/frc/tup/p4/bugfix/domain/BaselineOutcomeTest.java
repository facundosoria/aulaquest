package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BaselineOutcomeTest {

    @Test
    void isReadyWhenSomeTestFailsWithTheOriginalCode() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null, List.of(
                passing("CalcTest#adds"), failing("CalcTest#divides"), failing("CalcTest#averages"))));

        assertThat(outcome.status()).isEqualTo(BaselineStatus.READY);
        assertThat(outcome.failingTests()).containsExactly("CalcTest#averages", "CalcTest#divides");
        assertThat(outcome.passingTests()).containsExactly("CalcTest#adds");
        assertThat(outcome.reason()).isNull();
    }

    @Test
    void isInvalidWhenEveryTestPassesWithTheOriginalCode() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null, List.of(passing("CalcTest#adds"))));

        assertThat(outcome.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(outcome.failingTests()).isEmpty();
        assertThat(outcome.passingTests()).containsExactly("CalcTest#adds");
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.NO_FAILING_TEST);
    }

    @Test
    void failsWhenTheOriginalCodeDoesNotCompile() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of("Calc.java:3: error", List.of()));

        assertThat(outcome.status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.COMPILATION_PREFIX + "Calc.java:3: error");
    }

    @Test
    void failsWhenNoTestRan() {
        assertThat(BaselineOutcome.of(RunnerResult.of(null, List.of())).status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(BaselineOutcome.of(RunnerResult.of(null, null)).reason()).isEqualTo(BaselineOutcome.NO_TEST);
    }

    @Test
    void failsWhenAReportedCaseTimedOutEvenIfAnotherCaseFailed() {
        CaseResult timedOut = CaseResult.builder().caseId("CalcTest#slow").passed(false).timedOut(true).build();
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null,
                List.of(failing("CalcTest#divides"), timedOut)));

        assertThat(outcome.status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(outcome.failingTests()).isEmpty();
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.INCOMPLETE_RUN);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.INCOMPLETE_RUN);
    }

    @Test
    void completedSuiteWithExpectedFailingTestsCanBeReady() {
        RunnerResult result = RunnerResult.fromSandbox(null, List.of(passing("CalcTest#adds"),
                failing("CalcTest#divides")), null,
                List.of(new ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome("hidden", null, false,
                        null, null, true)));

        assertThat(BaselineOutcome.of(result).status()).isEqualTo(BaselineStatus.READY);
    }

    @Test
    void incompleteSuiteCannotBeUsedEvenWhenItReportedAFailingTest() {
        RunnerResult result = RunnerResult.fromSandbox(null, List.of(failing("CalcTest#divides")), null,
                List.of(new ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome("hidden", null, false,
                        null, null, false)));

        assertThat(BaselineOutcome.of(result).status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(BaselineOutcome.of(result).reason()).isEqualTo(BaselineOutcome.INCOMPLETE_RUN);
    }

    @Test
    void countsARepeatedTestOnce() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null, List.of(
                failing("CalcTest#divides"), failing("CalcTest#divides"))));

        assertThat(outcome.failingTests()).containsExactly("CalcTest#divides");
    }

    @Test
    void failsWhenASelectedComponentDoesNotCompileEvenIfTheOtherOneHasAFailingTest() {
        // What the Sandbox answered for a Spring Boot + TypeScript draft whose hidden frontend test imports a
        // missing module: the backend compiled and has the bug, the frontend did not compile and left no test.
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(failing("ShippingBoundaryTest#atTheThreshold"),
                passing("ShippingRulesTest#emptyCart")), new BigDecimal("30"), List.of(), List.of(
                        component("api", ComponentOutcome.COMPILATION_OK),
                        component("web", ComponentOutcome.COMPILATION_FAILED)));

        BaselineOutcome outcome = BaselineOutcome.of(run);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.COMPILATION_PREFIX + "component web");
        assertThat(outcome.failingTests()).isEmpty();
        assertThat(outcome.passingTests()).isEmpty();
    }

    @Test
    void namesEveryComponentThatDoesNotCompile() {
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(failing("T#bug")), null, List.of(), List.of(
                component("api", ComponentOutcome.COMPILATION_FAILED),
                component("web", ComponentOutcome.COMPILATION_FAILED),
                component("db", ComponentOutcome.COMPILATION_OK)));

        assertThat(BaselineOutcome.of(run).reason())
                .isEqualTo(BaselineOutcome.COMPILATION_PREFIX + "components api, web");
    }

    @Test
    void aComponentWithoutHiddenTestsOrEveryComponentCompiledKeepsTheBaselineReady() {
        for (String other : List.of(ComponentOutcome.COMPILATION_OK, ComponentOutcome.COMPILATION_NO_HIDDEN_TESTS)) {
            RunnerResult run = RunnerResult.fromSandbox(null, List.of(failing("T#bug"), passing("T#ok")), null,
                    List.of(), List.of(component("api", ComponentOutcome.COMPILATION_OK), component("web", other)));

            assertThat(BaselineOutcome.of(run).status()).isEqualTo(BaselineStatus.READY);
        }
    }

    static ComponentOutcome component(String id, String compilation) {
        return new ComponentOutcome(id, "COMPLETED", compilation,
                ComponentOutcome.COMPILATION_FAILED.equals(compilation) ? ComponentOutcome.REASON_COMPILATION_FAILED
                        : null, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    static CaseResult passing(String id) {
        return CaseResult.builder().caseId(id).passed(true).build();
    }

    static CaseResult failing(String id) {
        return CaseResult.builder().caseId(id).passed(false).build();
    }

    @Test
    void skippedCasesDoNotPreventAReadyBaselineOrCountAsEvidence() {
        CaseResult omitted = CaseResult.builder().caseId("T#skipped").passed(false).notExecuted(true).build();
        CaseResult skipped = CaseResult.builder().caseId("T#skipped").passed(false).ignored(true).build();
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null,
                List.of(passing("T#equal"), failing("T#bug"), skipped)));
        assertThat(outcome.status()).isEqualTo(BaselineStatus.READY);
        assertThat(outcome.failingTests()).containsExactly("T#bug");
        assertThat(outcome.passingTests()).containsExactly("T#equal");
    }


    @Test
    void skippedSandboxCasesAreIgnoredButUnrunAndUnknownCasesKeepTheRunIncomplete() {
        for (String state : List.of("NOT_RUN", "UNKNOWN")) {
            var payload = ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.builder()
                    .schemaVersion(1).status("COMPLETED").compiled(true)
                    .tests(List.of(ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.TestPayload.builder()
                            .className("T").methodName("omitted").state(state).build())).build();
            var result = new ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter()
                    .toResultV2(java.util.UUID.randomUUID().toString(), payload);
            assertThat(BaselineOutcome.of(result.getRunnerResult()).status()).isEqualTo(BaselineStatus.FAILED);
        }
        var payload = ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.builder()
                .schemaVersion(1).status("COMPLETED").compiled(true)
                .tests(List.of(
                        ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.TestPayload.builder()
                                .className("T").methodName("bug").state("FAILED").build(),
                        ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.TestPayload.builder()
                                .className("T").methodName("ignored").state("SKIPPED").build()))
                .build();
        var result = new ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter()
                .toResultV2(java.util.UUID.randomUUID().toString(), payload);
        BaselineOutcome outcome = BaselineOutcome.of(result.getRunnerResult());
        assertThat(outcome.status()).isEqualTo(BaselineStatus.READY);
        assertThat(outcome.failingTests()).containsExactly("T#bug");
    }

    @Test
    void aNormalizedIncompleteSuiteCannotCertifyTheTestsThatDidRun() {
        var payload = ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.builder()
                .schemaVersion(1).status("COMPLETED").compiled(true)
                .suites(List.of(ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.SuitePayload.builder()
                        .id("broken-suite").status("ERROR").build()))
                .tests(List.of(ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload.TestPayload.builder()
                        .className("T").methodName("actualFailure").state("FAILED").build())).build();
        var result = new ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter()
                .toResultV2(java.util.UUID.randomUUID().toString(), payload);
        assertThat(BaselineOutcome.of(result.getRunnerResult()).status()).isEqualTo(BaselineStatus.FAILED);
    }

}
