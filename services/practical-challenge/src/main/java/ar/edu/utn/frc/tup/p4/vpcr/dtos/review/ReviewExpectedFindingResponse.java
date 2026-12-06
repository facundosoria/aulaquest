package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Private authoring projection for an expected finding.
 * @param title finding title
 * @param severity finding severity
 * @param filePath referenced file
 * @param anchors finding anchors
 * @param explanation optional explanation
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewExpectedFindingResponse(
        String title,
        String severity,
        @JsonProperty("file_path") String filePath,
        List<Anchor> anchors,
        String explanation) {

    /** Creates an immutable response projection. */
    public ReviewExpectedFindingResponse {
        anchors = List.copyOf(anchors);
    }

    /** Private authoring projection for an expected finding anchor.
     * @param side diff side
     * @param startLine inclusive first line
     * @param endLine inclusive last line
     * @param diffHash version diff hash
     * @param fingerprint selected-content fingerprint
     * @param stale whether teacher intervention is required
     */
    public record Anchor(
            String side,
            @JsonProperty("start_line") Integer startLine,
            @JsonProperty("end_line") Integer endLine,
            @JsonProperty("diff_hash") String diffHash,
            String fingerprint,
            boolean stale) {
    }
}
