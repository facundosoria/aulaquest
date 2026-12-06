package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.List;

/** Immutable authorized projection of an editor preview execution. */
@Value
@Builder
public class BugFixPreviewView {

    /** Stable preview identifier. */
    private final String previewId;
    /** Current execution state. */
    private final BugFixPreviewStatus status;
    /** Identifiers of tests that failed. */
    private final List<String> failingTests;
    /** Identifiers of tests that passed. */
    private final List<String> passingTests;
    /** Where the executed tests came from. */
    private final PreviewTestSource testSource;
    /** Digest of the exact snapshot this result refers to, for draft previews. */
    private final String snapshotDigest;
    /** Visible tests that failed. */
    private final List<String> visibleFailingTests;
    /** Visible tests that passed. */
    private final List<String> visiblePassingTests;
    /** Private tests that failed. */
    private final List<String> privateFailingTests;
    /** Private tests that passed. */
    private final List<String> privatePassingTests;
    /** Reason the execution is unusable. */
    private final String reason;
    /** Time the execution was requested. */
    private final Instant requestedAt;
    /** Time the execution completed. */
    private final Instant completedAt;

    /**
     * Stable classification of the result for preview and save clients.
     * @return error code, or null when ready
     */
    public PracticalErrorCode getErrorCode() {
        return BugFixPreviewErrors.code(status, reason);
    }

    /**
     * Copies execution facts into an immutable view.
     * @param preview configured preview
     * @return the of result
     */
    public static BugFixPreviewView of(BugFixPreviewEntity preview) {
        return BugFixPreviewView.builder()
                .previewId(preview.getId().toString())
                .status(preview.getStatus())
                .failingTests(List.copyOf(preview.failingTestIds()))
                .passingTests(List.copyOf(preview.passingTestIds()))
                .testSource(preview.getTestSource())
                .snapshotDigest(preview.getSnapshotDigest())
                .visibleFailingTests(List.copyOf(preview.visibleFailingTestIds()))
                .visiblePassingTests(List.copyOf(preview.visiblePassingTestIds()))
                .privateFailingTests(List.copyOf(preview.privateFailingTestIds()))
                .privatePassingTests(List.copyOf(preview.privatePassingTestIds()))
                .reason(preview.getReason())
                .requestedAt(preview.getRequestedAt())
                .completedAt(preview.getCompletedAt())
                .build();
    }
}
