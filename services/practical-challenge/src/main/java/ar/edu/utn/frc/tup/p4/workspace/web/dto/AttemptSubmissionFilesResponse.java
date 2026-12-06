package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Files from the immutable submitted commit, never the current branch head.
 * @param attemptId the authorized attempt identifier
 * @param files the allowed textual submission files
 * @param submittedSha the immutable submission commit
 */
public record AttemptSubmissionFilesResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("submitted_sha") String submittedSha,
        List<WorkspaceFileResponse> files) {
}
