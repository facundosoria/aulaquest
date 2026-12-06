package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffStatus;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/** Student-safe projection of the content pinned to an attempt.
 * @param contentVersionId pinned version
 * @param title challenge title
 * @param statement challenge statement
 * @param language programming language
 * @param pullRequest pull-request metadata
 * @param conventions review conventions
 * @param severityScale allowed severities
 * @param limits submission limits
 * @param diff structured diff
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewContentStudentResponse(
        @JsonProperty("content_version_id") UUID contentVersionId,
        String title,
        String statement,
        String language,
        @JsonProperty("pull_request") ReviewChallengeRequest.PullRequest pullRequest,
        List<String> conventions,
        @JsonProperty("severity_scale") List<String> severityScale,
        Limits limits,
        DiffResponse diff) {

    /** Student-visible authoring limits.
     * @param maxComments maximum comments
     * @param maxBodyChars maximum body size
     * @param maxSuggestedFixChars maximum suggested-fix size
     * @param maxSummaryChars maximum summary size
     */
    public record Limits(
            @JsonProperty("max_comments") int maxComments,
            @JsonProperty("max_body_chars") int maxBodyChars,
            @JsonProperty("max_suggested_fix_chars") int maxSuggestedFixChars,
            @JsonProperty("max_summary_chars") int maxSummaryChars) { }

    /** Structured diff envelope.
     * @param files file diffs
     */
    public record DiffResponse(List<FileDiffResponse> files) { }

    /** Structured file diff without private source snapshots.
     * @param path file path
     * @param status file status
     * @param additions added lines
     * @param deletions deleted lines
     * @param hunks structured hunks
     */
    public record FileDiffResponse(
            String path,
            DiffStatus status,
            int additions,
            int deletions,
            List<HunkResponse> hunks) {
        /** Converts a domain file diff to the student contract. */
        public static FileDiffResponse from(FileDiff value) {
            int additions = (int) value.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                    .filter(line -> line.type() == DiffLineType.ADD).count();
            int deletions = (int) value.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                    .filter(line -> line.type() == DiffLineType.DELETE).count();
            return new FileDiffResponse(value.path(), value.status(), additions, deletions,
                    value.hunks().stream().map(HunkResponse::from).toList());
        }
    }

    /** Structured diff hunk.
     * @param oldStart original start line
     * @param oldCount original line count
     * @param newStart modified start line
     * @param newCount modified line count
     * @param lines structured lines
     */
    public record HunkResponse(
            @JsonProperty("old_start") int oldStart,
            @JsonProperty("old_count") int oldCount,
            @JsonProperty("new_start") int newStart,
            @JsonProperty("new_count") int newCount,
            List<DiffLineResponse> lines) {
        /** Converts a domain hunk to the student contract. */
        public static HunkResponse from(Hunk value) {
            return new HunkResponse(value.oldStart(), value.oldCount(), value.newStart(), value.newCount(),
                    value.lines().stream().map(DiffLineResponse::from).toList());
        }
    }

    /** Structured diff line.
     * @param kind contract line kind
     * @param oldLine original line number
     * @param newLine modified line number
     * @param content line content
     * @param noNewlineAtEndOfFile whether the side has no final newline
     */
    public record DiffLineResponse(
            @JsonProperty("kind") String kind,
            @JsonProperty("old_line") Integer oldLine,
            @JsonProperty("new_line") Integer newLine,
            String content,
            @JsonProperty("no_newline_at_end_of_file") boolean noNewlineAtEndOfFile) {
        /** Converts a domain line to the student contract. */
        public static DiffLineResponse from(DiffLine value) {
            String kind = switch (value.type()) {
                case ADD -> "ADD";
                case DELETE -> "DEL";
                case CONTEXT -> "CTX";
            };
            return new DiffLineResponse(kind, value.oldLine(), value.newLine(), value.content(),
                    value.noNewlineAtEndOfFile());
        }
    }
}
