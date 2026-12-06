package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The rule of a bug-fixing challenge graded per component: the run against the original code and the student's run
 * report the cases of a Java backend and of a Vitest frontend in one list, so the bug can sit in either of them and
 * only the components where a test failed with the original code have something to fix.
 */
class ComposedBugFixVerdictTest {

    private static final String JAVA_SUM = "ar.edu.utn.hidden.GeneratedBugFixTest#sumAddsBothArguments";

    private static final String JAVA_KEEP = "ar.edu.utn.hidden.MainTest#exampleTestPasses";

    private static final String WEB_TOTAL = "tests/hidden/price.test.ts#total > adds the tax#0";

    private static final String WEB_KEEP = "tests/hidden/price.test.ts#total > formats#0";

    private static CaseResult passing(String id) {
        return CaseResult.builder().caseId(id).passed(true).build();
    }

    private static CaseResult failing(String id) {
        return CaseResult.builder().caseId(id).passed(false).build();
    }

    @Test
    void aBugOnlyInTheFrontendIsFixedWhenItsTestPassesAndTheBackendKeepsPassing() {
        BugFixVerdict verdict = BugFixVerdict.ofExecutedTests(List.of(WEB_TOTAL),
                List.of(JAVA_SUM, JAVA_KEEP, WEB_KEEP), RunnerResult.of(null, List.of(passing(JAVA_SUM),
                        passing(JAVA_KEEP), passing(WEB_TOTAL), passing(WEB_KEEP))));

        assertThat(verdict.metWithoutRegressions()).isTrue();
        assertThat(verdict.required()).isEqualTo(1);
    }

    @Test
    void aBugOnlyInTheBackendIsNotFixedByTouchingTheFrontend() {
        BugFixVerdict verdict = BugFixVerdict.ofExecutedTests(List.of(JAVA_SUM), List.of(JAVA_KEEP, WEB_TOTAL),
                RunnerResult.of(null, List.of(failing(JAVA_SUM), passing(JAVA_KEEP), passing(WEB_TOTAL))));

        assertThat(verdict.met()).isFalse();
        assertThat(verdict.stillFailing()).containsExactly(JAVA_SUM);
    }

    @Test
    void bugsInBothComponentsNeedBothFixed() {
        List<String> failing = List.of(JAVA_SUM, WEB_TOTAL);

        assertThat(BugFixVerdict.ofExecutedTests(failing, List.of(), RunnerResult.of(null,
                List.of(passing(JAVA_SUM), failing(WEB_TOTAL)))).met()).isFalse();
        assertThat(BugFixVerdict.ofExecutedTests(failing, List.of(), RunnerResult.of(null,
                List.of(passing(JAVA_SUM), passing(WEB_TOTAL)))).met()).isTrue();
    }

    @Test
    void aFrontendThatDidNotRunInTheAttemptLeavesItsBugUnfixedAndItsTestsAsRegressions() {
        BugFixVerdict verdict = BugFixVerdict.ofExecutedTests(List.of(WEB_TOTAL), List.of(JAVA_SUM, WEB_KEEP),
                RunnerResult.of(null, List.of(passing(JAVA_SUM))));

        assertThat(verdict.met()).isFalse();
        assertThat(verdict.regressions()).containsExactly(WEB_KEEP);
    }

    @Test
    void aBaselineWhereNoComponentFailedRequiresNothingAndIsNeverMet() {
        assertThat(BugFixVerdict.ofExecutedTests(List.of(), List.of(JAVA_SUM, WEB_TOTAL), RunnerResult.of(null,
                List.of(passing(JAVA_SUM), passing(WEB_TOTAL)))).met()).isFalse();
    }
}
