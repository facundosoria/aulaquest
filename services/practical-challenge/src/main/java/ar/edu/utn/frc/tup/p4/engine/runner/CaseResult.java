package ar.edu.utn.frc.tup.p4.engine.runner;

import lombok.Builder;
import lombok.Value;

/**
 * Outcome of running one test case in the sandbox.
 */
@Value
@Builder
public class CaseResult {

    /**
     * Id of the {@link TestCase} this result belongs to.
     */
    private final String caseId;

    /**
     * Suite the case belongs to in the grading manifest, or {@code null} when
     * the answer does not say (the legacy report path). It is what attributes a
     * case to the suite whose visibility decides whether the student may see
     * it.
     */
    private final String suite;

    /**
     * What the student may see of the suite this case belongs to, resolved when
     * the answer was read. It is what the student projection filters by.
     */
    private final SuiteVisibility visibility;

    /**
     * Whether the solution's output matched the expected one.
     */
    private final boolean passed;

    /** Whether the case did not execute, or represents only a synthetic suite failure. */
    private final boolean notExecuted;

    /**
     * Whether the runner deliberately skipped this case, so it is not
     * evidence for a baseline.
     */
    private final boolean ignored;

    /**
     * Time the case took to run, in milliseconds. Meaningless while
     * {@link #timeUnknown} is set.
     */
    private final long executionTimeMs;

    /**
     * Whether the sandbox did not report how long the case took. An unknown
     * time is never read as zero: the performance dimension does not score it.
     */
    private final boolean timeUnknown;

    /**
     * Peak memory the case used, in kilobytes, or {@code null} when it was not
     * measured (the sandbox does not report it), which is not the same as zero.
     */
    private final Long ramKb;

    /**
     * Whether the case was aborted for exceeding the sandbox's time
     * budget. A timed-out case is never {@code passed}.
     */
    private final boolean timedOut;

    /**
     * Name of the case that is safe to show the student (the test's
     * {@code @DisplayName}, e.g. "caso: lista vacía"), or {@code null}
     * when the suite gave none. It says what the case checks, never the
     * value it expects.
     */
    private final String displayName;

    /**
     * Why the case did not pass, or {@code null} when it passed or the
     * runner could not tell.
     */
    private final CaseFailureKind failureKind;

    /**
     * Simple name of the exception the student's code threw (e.g.
     * {@code ArrayIndexOutOfBoundsException}), or {@code null}. The
     * exception message is never kept: it may echo test data.
     */
    private final String exceptionType;

    /**
     * Student's file where the failure happened, or {@code null}.
     */
    private final String errorFile;

    /**
     * Student's method where the failure happened, or {@code null}.
     */
    private final String errorMethod;

    /**
     * Line of {@link #errorFile} where the failure happened, or
     * {@code null}.
     */
    private final Integer errorLine;
}
