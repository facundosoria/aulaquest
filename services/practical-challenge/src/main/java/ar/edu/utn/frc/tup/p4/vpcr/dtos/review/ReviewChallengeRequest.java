package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/** Request used to create a VPCR challenge draft. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = false)
public class ReviewChallengeRequest {
    /** Challenge title. */
    @JsonProperty("title")
    private String title;
    /** Technical challenge statement. */
    @JsonProperty("statement")
    private String statement;
    /** Pull-request metadata. */
    @JsonProperty("pull_request")
    private PullRequest pullRequest;
    /** Team review conventions. */
    @JsonProperty("conventions")
    private List<String> conventions;
    /** Programming language. */
    @JsonProperty("language")
    private String language;
    /** Optimistic-concurrency version returned by the previous read. */
    @JsonProperty("lock_version")
    private Long lockVersion;
    /** Contract-shaped file inputs. */
    @JsonProperty("files")
    private List<FileInput> files;
    /** Findings expected from the student review; null means preserve the draft value. */
    @JsonProperty("expected_findings")
    private List<ExpectedFindingInput> expectedFindings;

    /** Pull-request metadata in the authoring contract. */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PullRequest {
        /** Pull-request number. */
        private Integer number;
        /** Pull-request title. */
        private String title;
        /** Pull-request description. */
        private String description;
        /** Fictional pull-request author. */
        private String author;
        /** Pull-request state. */
        private String state;
        /** Source branch. */
        @JsonProperty("head_branch")
        private String headBranch;
        /** Target branch. */
        @JsonProperty("base_branch")
        private String baseBranch;
    }

    /** Original and proposed content of one source file. */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class FileInput {
        /** Repository-relative path. */
        private String path;
        /** Original content, or null for a newly added file. */
        @JsonProperty("original_content")
        private String originalContent;
        /** Proposed content, or null for a deleted file. */
        @JsonProperty("modified_content")
        private String modifiedContent;
    }

    /** Finding expected from a student review. */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ExpectedFindingInput {
        /** Finding title. */
        private String title;
        /** Contract severity. */
        private String severity;
        /** Repository-relative file path. */
        @JsonProperty("file_path")
        private String filePath;
        /** Anchors belonging to this finding. */
        private List<ExpectedFindingAnchorInput> anchors;
        /** Optional explanation. */
        private String explanation;
    }

    /** Anchor selected in the structured diff. */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ExpectedFindingAnchorInput {
        /** Diff side. */
        private String side;
        /** Inclusive first line. */
        @JsonProperty("start_line")
        private Integer startLine;
        /** Inclusive last line. */
        @JsonProperty("end_line")
        private Integer endLine;
        /** Diff identity used when the anchor was created. */
        @JsonProperty("diff_hash")
        private String diffHash;
        /** Content fingerprint. */
        private String fingerprint;
    }
}
