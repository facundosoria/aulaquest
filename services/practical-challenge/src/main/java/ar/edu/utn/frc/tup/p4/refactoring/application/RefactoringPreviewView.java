package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewEntity;
import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** What the professor sees of an editor preview. */
@Value
@Builder(toBuilder = true)
@SuppressWarnings("PMD.CommentSize")
public class RefactoringPreviewView {

    /** Stable preview identifier. */
    private final String previewId;

    /** Its state. */
    private final BaselineStatus status;

    /** Draft metrics, null unless ready. */
    private final RefactoringMetrics metrics;

    /** Ids of the failed tests. */
    private final List<String> failingTests;

    /** Ids of the passed tests. */
    private final List<String> passingTests;

    /** Frozen baseline metrics, null when no READY baseline exists. */
    private final RefactoringMetrics baselineMetrics;

    /** Complexity improvement against the baseline, null without a baseline. */
    private final BigDecimal complexityImprovementPct;

    /** Style regression against the baseline, null without a baseline. */
    private final BigDecimal styleRegressionPct;

    /** Minimum complexity improvement configured by the policy, null without a baseline. */
    private final BigDecimal minComplexityImprovementPct;

    /** Maximum style regression configured by the policy, null without a baseline. */
    private final BigDecimal maxStyleRegressionPct;

    /** Why the preview is not usable, may be null. */
    private final String reason;

    /** When it was requested. */
    private final Instant requestedAt;

    /** When it ended, null while pending. */
    private final Instant completedAt;

    /**
     * Reads a preview.
     * @param preview the preview
     * @return its view
     */
    public static RefactoringPreviewView of(RefactoringPreviewEntity preview) {
        return RefactoringPreviewView.builder()
                .previewId(preview.getId().toString())
                .status(preview.getStatus())
                .metrics(preview.metrics())
                .failingTests(List.copyOf(preview.failingTestIds()))
                .passingTests(List.copyOf(preview.passingTestIds()))
                .reason(preview.getReason())
                .baselineMetrics(null)
                .complexityImprovementPct(null)
                .styleRegressionPct(null)
                .minComplexityImprovementPct(null)
                .maxStyleRegressionPct(null)
                .requestedAt(preview.getRequestedAt())
                .completedAt(preview.getCompletedAt())
                .build();
    }
}
