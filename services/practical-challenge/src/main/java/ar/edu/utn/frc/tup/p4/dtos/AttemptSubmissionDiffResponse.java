package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Allowed changes from the verified base to the immutable submission.
 * @param attemptId the authorized attempt identifier
 * @param baseSha the verified starting commit of the attempt repository
 * @param submittedSha the immutable submission commit
 * @param truncated whether GitHub stopped listing files at its cap
 * @param files the allowed changed files
 */
public record AttemptSubmissionDiffResponse(
        @Schema(description = "Authorized attempt identifier")
        @JsonProperty("attempt_id") String attemptId,
        @Schema(description = "Verified starting commit of the attempt repository, the diff base")
        @JsonProperty("base_sha") String baseSha,
        @Schema(description = "Immutable submission commit, the diff head")
        @JsonProperty("submitted_sha") String submittedSha,
        @Schema(description = "True when GitHub reached its compare cap and the file list may be incomplete")
        boolean truncated,
        @Schema(description = "Allowed changed files; hidden and test paths are never listed")
        List<AttemptSubmissionFileChangeResponse> files) {
}
