package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffStatus;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Non-persistent authoring preview containing only structured diff data.
 * @param files structured file diffs
 * @param warnings non-blocking validation warnings
 * @param diffHash identity of the complete structured diff
 */
public record ReviewChallengePreviewResponse(
        List<DiffFile> files,
        List<String> warnings,
        @JsonProperty("diff_hash")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String diffHash) {

    /** Creates a preview response with immutable collections. */
    public ReviewChallengePreviewResponse {
        files = List.copyOf(files);
        warnings = List.copyOf(warnings);
    }

    /** Structured file diff in the authoring contract.
     * @param path repository-relative path
     * @param status file status
     * @param additions added-line count
     * @param deletions deleted-line count
     * @param hunks structured hunks
     */
    public record DiffFile(
            String path,
            DiffStatus status,
            int additions,
            int deletions,
            List<DiffHunk> hunks) {

        /** Converts the domain diff to the authoring wire shape.
         * @param value domain diff
         * @return authoring diff
         */
        public static DiffFile from(FileDiff value) {
            int additions = value.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                    .mapToInt(line -> "ADD".equals(line.type().name()) ? 1 : 0).sum();
            int deletions = value.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                    .mapToInt(line -> "DELETE".equals(line.type().name()) ? 1 : 0).sum();
            return new DiffFile(value.path(), value.status(), additions, deletions,
                    value.hunks().stream().map(DiffHunk::from).toList());
        }
    }

    /** Structured diff hunk.
     * @param oldStart old starting line
     * @param oldCount old line count
     * @param newStart new starting line
     * @param newCount new line count
     * @param lines structured lines
     */
    public record DiffHunk(
            @JsonProperty("old_start") int oldStart,
            @JsonProperty("old_count") int oldCount,
            @JsonProperty("new_start") int newStart,
            @JsonProperty("new_count") int newCount,
            List<DiffLineValue> lines) {

        /** Converts a domain hunk.
         * @param value domain hunk
         * @return authoring hunk
         */
        public static DiffHunk from(Hunk value) {
            return new DiffHunk(value.oldStart(), value.oldCount(), value.newStart(), value.newCount(),
                    value.lines().stream().map(DiffLineValue::from).toList());
        }
    }

    /** Structured diff line.
     * @param kind contract line kind
     * @param oldLine old line number
     * @param newLine new line number
     * @param content line content
     * @param noNewlineAtEndOfFile whether the side has no final newline
     */
    public record DiffLineValue(
            String kind,
            @JsonProperty("old_line") Integer oldLine,
            @JsonProperty("new_line") Integer newLine,
            String content,
            @JsonProperty("no_newline_at_end_of_file") boolean noNewlineAtEndOfFile) {

        /** Converts a domain line to its contract kind.
         * @param value domain line
         * @return authoring line
         */
        public static DiffLineValue from(DiffLine value) {
            String kind = switch (value.type().name()) {
                case "ADD" -> "ADD";
                case "DELETE" -> "DEL";
                default -> "CTX";
            };
            return new DiffLineValue(kind, value.oldLine(), value.newLine(), value.content(),
                    value.noNewlineAtEndOfFile());
        }
    }
}
