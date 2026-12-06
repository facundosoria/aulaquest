package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Comment submitted against a VPCR diff. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewCommentInput {
    /** File path targeted by the comment. */
    @JsonProperty("file_path")
    private String filePath;
    /** Target kind. */
    @JsonProperty("target_type")
    private String targetType;
    /** First affected line. */
    @JsonProperty("start_line")
    private Integer startLine;
    /** Last affected line. */
    @JsonProperty("end_line")
    private Integer endLine;
    /** Diff side targeted by the comment. */
    @JsonProperty("side")
    private String side;
    /** Pull-request part targeted by the comment. */
    @JsonProperty("pr_part")
    private String prPart;
    /** Branch role associated with the comment. */
    @JsonProperty("branch_role")
    private String branchRole;
    /** Comment severity. */
    @JsonProperty("severity")
    private String severity;
    /** Human-readable comment body. */
    @JsonProperty("body")
    private String body;
    /** Optional replacement text. */
    @JsonProperty("suggested_fix")
    private String suggestedFix;
}
