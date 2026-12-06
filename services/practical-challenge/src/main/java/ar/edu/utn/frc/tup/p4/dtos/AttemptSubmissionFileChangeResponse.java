package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChangeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @param path the repository relative path in the submission
 * @param previousPath the path before the rename, only for renamed files
 * @param status the change kind
 * @param additions the number of added lines
 * @param deletions the number of removed lines
 * @param patch the unified diff, or null when GitHub omits it
 */
public record AttemptSubmissionFileChangeResponse(
        @Schema(description = "Repository relative path in the submitted commit")
        String path,
        @Schema(description = "Path before the rename, present only for RENAMED files")
        @JsonProperty("previous_path") String previousPath,
        @Schema(description = "Change kind: ADDED, MODIFIED, REMOVED or RENAMED")
        SubmissionFileChangeStatus status,
        @Schema(description = "Number of added lines")
        int additions,
        @Schema(description = "Number of removed lines")
        int deletions,
        @Schema(description = "Unified diff of the file, null when the provider omits it", nullable = true)
        String patch) {
}
