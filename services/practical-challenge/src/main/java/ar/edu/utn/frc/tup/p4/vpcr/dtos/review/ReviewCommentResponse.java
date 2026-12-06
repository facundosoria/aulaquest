package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/** Public projection of a persisted student review comment.
 * @param id comment identifier
 * @param position comment order
 * @param filePath file path
 * @param targetType target type
 * @param startLine first line
 * @param endLine last line
 * @param side diff side
 * @param prPart pull-request part
 * @param branchRole branch role
 * @param severity severity
 * @param body comment body
 * @param suggestedFix suggested fix
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewCommentResponse(
        UUID id,
        int position,
        @JsonProperty("file_path") String filePath,
        @JsonProperty("target_type") String targetType,
        @JsonProperty("start_line") Integer startLine,
        @JsonProperty("end_line") Integer endLine,
        String side,
        @JsonProperty("pr_part") String prPart,
        @JsonProperty("branch_role") String branchRole,
        String severity,
        String body,
        @JsonProperty("suggested_fix") String suggestedFix) { }
