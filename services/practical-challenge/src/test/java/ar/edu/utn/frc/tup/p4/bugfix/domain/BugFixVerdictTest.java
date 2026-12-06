package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcomeTest.failing;
import static ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcomeTest.passing;
import static org.assertj.core.api.Assertions.assertThat;

class BugFixVerdictTest {

    private static final List<String> FAILED_BEFORE = List.of("CalcTest#divides", "CalcTest#averages");

    private static final List<String> PASSED_BEFORE = List.of("CalcTest#adds");

    @Test
    void isMetWhenEveryTestThatFailedBeforePassesNow() {
        BugFixVerdict verdict = BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE, RunnerResult.of(null, List.of(
                passing("CalcTest#divides"), passing("CalcTest#averages"), passing("CalcTest#adds"))));

        assertThat(verdict.met()).isTrue();
        assertThat(verdict.required()).isEqualTo(2);
        assertThat(verdict.fixed()).isEqualTo(2);
        assertThat(verdict.stillFailing()).isEmpty();
        assertThat(verdict.regressions()).isEmpty();
    }

    @Test
    void isNotMetWhileATestThatFailedBeforeStillFails() {
        BugFixVerdict verdict = BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE, RunnerResult.of(null, List.of(
                passing("CalcTest#divides"), failing("CalcTest#averages"), passing("CalcTest#adds"))));

        assertThat(verdict.met()).isFalse();
        assertThat(verdict.fixed()).isEqualTo(1);
        assertThat(verdict.stillFailing()).containsExactly("CalcTest#averages");
    }

    @Test
    void reportsRegressionsWithoutDecidingTheVerdict() {
        BugFixVerdict verdict = BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE, RunnerResult.of(null, List.of(
                passing("CalcTest#divides"), passing("CalcTest#averages"), failing("CalcTest#adds"))));

        assertThat(verdict.met()).isTrue();
        assertThat(verdict.regressions()).containsExactly("CalcTest#adds");
    }

    @Test
    void metWithoutRegressionsAlsoRequiresEveryOriginallyPassingTestToStillPass() {
        RunnerResult broken = RunnerResult.of(null, List.of(
                passing("CalcTest#divides"), passing("CalcTest#averages"), failing("CalcTest#adds")));
        RunnerResult kept = RunnerResult.of(null, List.of(
                passing("CalcTest#divides"), passing("CalcTest#averages"), passing("CalcTest#adds")));

        assertThat(BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE, broken).metWithoutRegressions()).isFalse();
        assertThat(BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE, kept).metWithoutRegressions()).isTrue();
    }

    @Test
    void onlyTheExecutedTestsVariantRefusesASkippedCaseAsEvidence() {
        RunnerResult skipped = RunnerResult.of(null, List.of(passing("CalcTest#divides"), passing("CalcTest#averages"),
                CaseResult.builder().caseId("CalcTest#adds").passed(true).ignored(true).build()));

        assertThat(BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE, skipped).regressions()).isEmpty();
        assertThat(BugFixVerdict.ofExecutedTests(FAILED_BEFORE, PASSED_BEFORE, skipped).regressions())
                .containsExactly("CalcTest#adds");
    }

    @Test
    void countsATestTheRunDoesNotReportAsNotPassing() {
        BugFixVerdict verdict = BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE,
                RunnerResult.of(null, List.of(passing("CalcTest#divides"))));

        assertThat(verdict.stillFailing()).containsExactly("CalcTest#averages");
        assertThat(verdict.regressions()).containsExactly("CalcTest#adds");
    }

    @Test
    void fixesNothingWhenTheSolutionDoesNotCompile() {
        BugFixVerdict verdict = BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE,
                RunnerResult.of("Calc.java:3: error", List.of()));

        assertThat(verdict.met()).isFalse();
        assertThat(verdict.fixed()).isZero();
        assertThat(BugFixVerdict.of(FAILED_BEFORE, PASSED_BEFORE, null).fixed()).isZero();
    }

    @Test
    void isNeverMetWithoutATestToFix() {
        assertThat(BugFixVerdict.of(List.of(), PASSED_BEFORE,
                RunnerResult.of(null, List.of(passing("CalcTest#adds")))).met()).isFalse();
    }
}
