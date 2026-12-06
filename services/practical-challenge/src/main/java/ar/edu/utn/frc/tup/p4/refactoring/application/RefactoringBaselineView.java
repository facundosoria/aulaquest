package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineReasonCategory;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.List;

/** What the professor sees of a baseline run. */
@Value
@Builder
public class RefactoringBaselineView {

    /** The run. */
    private final String baselineId;

    /** Its state. */
    private final BaselineStatus status;

    /** The template commit that was run. */
    private final String templateCommitSha;

    /** The tests commit that was run. */
    private final String testsCommitSha;

    /** The language of the starter. */
    private final String language;

    /** The identity hash of the starter. */
    private final String sourceHash;

    /** Ids of the failed tests. */
    private final List<String> failingTests;

    /** Ids of the passed tests. */
    private final List<String> passingTests;

    /** The computed metrics, null unless ready. */
    private final RefactoringMetrics metrics;

    /** Why the run is not usable, may be null. */
    private final String reason;

    /** Stable category of a terminal reason, null while the run is not terminal. */
    private final BaselineReasonCategory reasonCategory;

    /** When it was requested. */
    private final Instant requestedAt;

    /** When it ended, null while pending. */
    private final Instant completedAt;

    /**
     * Reads a run.
     * @param baseline the run
     * @return its view
     */
    public static RefactoringBaselineView of(RefactoringBaselineEntity baseline) {
        return RefactoringBaselineView.builder()
                .baselineId(baseline.getId().toString())
                .status(baseline.getStatus())
                .templateCommitSha(baseline.getTemplateCommitSha())
                .testsCommitSha(baseline.getTestsCommitSha())
                .language(baseline.getLanguage())
                .sourceHash(baseline.getSourceHash())
                .failingTests(List.copyOf(baseline.failingTestIds()))
                .passingTests(List.copyOf(baseline.passingTestIds()))
                .metrics(baseline.metrics())
                .reason(baseline.getReason())
                .reasonCategory(BaselineReasonCategory.from(baseline.getStatus(), baseline.getReason()))
                .requestedAt(baseline.getRequestedAt())
                .completedAt(baseline.getCompletedAt())
                .build();
    }
}
