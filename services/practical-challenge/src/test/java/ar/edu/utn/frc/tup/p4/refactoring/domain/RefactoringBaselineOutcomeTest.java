package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringBaselineOutcomeTest {

    private static final RefactoringMetrics METRICS = new RefactoringMetrics(BigDecimal.valueOf(50),
            BigDecimal.valueOf(70), 5, 2, 1, 1);

    @Test
    void isReadyWhenTheStarterPassesEveryTestAndMetricsExist() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null,
                List.of(passing("T#a"), passing("T#b"))), METRICS);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.READY);
        assertThat(outcome.passingTests()).containsExactly("T#a", "T#b");
        assertThat(outcome.metrics()).isSameAs(METRICS);
    }

    @Test
    void isInvalidWhenTheStarterFailsItsOwnSuite() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null,
                List.of(passing("T#a"), failing("T#b"))), METRICS);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(outcome.failingTests()).containsExactly("T#b");
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.STARTER_FAILS);
    }

    @Test
    void isInvalidWhenATestIsSkipped() {
        CaseResult skipped = CaseResult.builder().caseId("T#skipped").passed(false).ignored(true).build();
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null, List.of(skipped)), METRICS);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.OMITTED_TESTS);
    }

    @Test
    void isInvalidWhenATestWasNotExecuted() {
        CaseResult notExecuted = CaseResult.builder().caseId("T#omitted").passed(false).notExecuted(true).build();
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null, List.of(notExecuted)), METRICS);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.OMITTED_TESTS);
    }

    @Test
    void isInvalidWhenNoMetricsExist() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of(null, List.of(passing("T#a"))), null);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.NO_METRICS);
    }

    @Test
    void isInvalidWhenNoTestRan() {
        assertThat(BaselineOutcome.of(RunnerResult.of(null, List.of()), METRICS).status())
                .isEqualTo(BaselineStatus.INVALID);
    }

    @Test
    void failsWhenTheStarterDoesNotCompile() {
        BaselineOutcome outcome = BaselineOutcome.of(RunnerResult.of("Main.java:1: error", List.of()), METRICS);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.COMPILATION_PREFIX + "Main.java:1: error");
    }

    @Test
    void failsWhenASelectedComponentOfTheStarterDoesNotCompile() {
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(passing("T#a")), null, List.of(), List.of(
                new ComponentOutcome("api", "COMPLETED", ComponentOutcome.COMPILATION_OK, null,
                        BigDecimal.ONE, BigDecimal.ONE),
                new ComponentOutcome("web", "COMPLETED", ComponentOutcome.COMPILATION_FAILED,
                        ComponentOutcome.REASON_COMPILATION_FAILED, BigDecimal.ZERO, BigDecimal.ZERO)));

        BaselineOutcome outcome = BaselineOutcome.of(run, METRICS);

        assertThat(outcome.status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(outcome.reason()).isEqualTo(BaselineOutcome.COMPILATION_PREFIX + "component web");
        assertThat(BaselineReasonCategory.from(outcome.status(), outcome.reason()))
                .isEqualTo(BaselineReasonCategory.COMPILATION_FAILED);
    }

    @Test
    void failsWhenACaseTimedOut() {
        CaseResult timedOut = CaseResult.builder().caseId("T#slow").passed(false).timedOut(true).build();

        assertThat(BaselineOutcome.of(RunnerResult.of(null, List.of(timedOut)), METRICS).status())
                .isEqualTo(BaselineStatus.FAILED);
    }

    private static CaseResult passing(String id) {
        return CaseResult.builder().caseId(id).passed(true).build();
    }

    private static CaseResult failing(String id) {
        return CaseResult.builder().caseId(id).passed(false).build();
    }
}
