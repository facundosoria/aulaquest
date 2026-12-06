package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Request to preview the identity of an anchor on the served diff.
 * Carries the unsaved draft and the inclusive range on the OLD or NEW side.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewAnchorPreviewRequest {
    /** Current authoring draft content. */
    @JsonProperty("content")
    @NotNull
    private ReviewChallengeRequest content;
    /** Anchor range to validate against the diff. */
    @JsonProperty("anchor")
    @NotNull
    private AnchorInput anchor;

    /** Anchor range input, on the OLD or NEW side. */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AnchorInput {
        /** Repository-relative file path. */
        @JsonProperty("file_path")
        @NotBlank
        private String filePath;
        /** Diff side. */
        @JsonProperty("side")
        @NotNull
        private String side;
        /** Inclusive first line. */
        @JsonProperty("start_line")
        @NotNull
        @Min(1)
        private Integer startLine;
        /** Inclusive last line. */
        @JsonProperty("end_line")
        @NotNull
        @Min(1)
        private Integer endLine;
    }
}
