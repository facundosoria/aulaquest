package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.List;

/**
 * What the professor sees of a run against the original code.
 */
@Value
@Builder
public class BugFixBaselineView {

    /** The run. */
    private final String baselineId;

    /** Its state. */
    private final BaselineStatus status;

    /** The template commit that was run. */
    private final String templateCommitSha;

    /** The tests commit that was run, may be null. */
    private final String testsCommitSha;

    /** Ids of the tests that failed with the original code. */
    private final List<String> failingTests;

    /** Ids of the tests that passed with the original code. */
    private final List<String> passingTests;

    /** Why the run is not usable, may be null. */
    private final String reason;

    /** When it was requested. */
    private final Instant requestedAt;

    /** When it ended, null while pending. */
    private final Instant completedAt;

    /**
     * Reads a run.
     * @param baseline the run
     * @return its view
     */
    public static BugFixBaselineView of(BugFixBaselineEntity baseline) {
        return BugFixBaselineView.builder()
                .baselineId(baseline.getId().toString())
                .status(baseline.getStatus())
                .templateCommitSha(baseline.getTemplateCommitSha())
                .testsCommitSha(baseline.getTestsCommitSha())
                .failingTests(List.copyOf(baseline.failingTestIds()))
                .passingTests(List.copyOf(baseline.passingTestIds()))
                .reason(baseline.getReason())
                .requestedAt(baseline.getRequestedAt())
                .completedAt(baseline.getCompletedAt())
                .build();
    }
}
