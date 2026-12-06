package ar.edu.utn.frc.tup.p4.bugfix.web.dto;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewView;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/** Result of a preview run against the current editor draft.
 * @param previewId stored preview identifier
 * @param status execution state
 * @param testSource where the executed tests came from
 * @param snapshotDigest digest of the exact snapshot the result refers to, for draft previews
 * @param failingTests identifiers of failed tests, visible and private
 * @param passingTests identifiers of passing tests, visible and private
 * @param visibleTests outcome of the tests visible to students
 * @param privateTests outcome of the private tests, the evidence that the bug is detected
 * @param reason reason an execution is unusable
 * @param errorCode stable classification for localized client feedback
 * @param requestedAt request timestamp
 * @param completedAt terminal timestamp */
@SuppressWarnings("PMD.CommentSize") // Document every field of the public response contract.
public record BugFixPreviewResponse(
        @JsonProperty("preview_id") String previewId,
        BugFixPreviewStatus status,
        @JsonProperty("test_source") PreviewTestSource testSource,
        @JsonProperty("snapshot_digest") String snapshotDigest,
        @JsonProperty("failing_tests") List<String> failingTests,
        @JsonProperty("passing_tests") List<String> passingTests,
        @JsonProperty("visible_tests") TestOutcome visibleTests,
        @JsonProperty("private_tests") TestOutcome privateTests,
        String reason,
        @JsonProperty("error_code") String errorCode,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("completed_at") Instant completedAt) {

    /**
     * Failed and passed tests of one visibility.
     * @param failing identifiers of failed tests
     * @param passing identifiers of passing tests
     */
    public record TestOutcome(List<String> failing, List<String> passing) { }

    /**
     * Maps the authorized execution view to the HTTP contract.
     * @param view authorized preview projection
     * @return the from result
     */
    public static BugFixPreviewResponse from(BugFixPreviewView view) {
        return new BugFixPreviewResponse(view.getPreviewId(), view.getStatus(), view.getTestSource(),
                view.getSnapshotDigest(), view.getFailingTests(), view.getPassingTests(),
                new TestOutcome(view.getVisibleFailingTests(), view.getVisiblePassingTests()),
                new TestOutcome(view.getPrivateFailingTests(), view.getPrivatePassingTests()),
                view.getReason(), view.getErrorCode() == null ? null : view.getErrorCode().code(),
                view.getRequestedAt(), view.getCompletedAt());
    }
}
