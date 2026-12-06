package ar.edu.utn.frc.tup.p4.authoring.web.dto;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Immutable snapshot of the exact files sent to the LLM for one operation.
 * @param operationId the operation id
 * @param challengeId the challenge id
 * @param baseRevision the persisted challenge revision
 * @param snapshotSha256 the canonical manifest hash
 * @param files the snapshot files in canonical order
 */
public record AuthoringSnapshotResponse(
        @JsonProperty("operation_id") String operationId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("base_revision") String baseRevision,
        @JsonProperty("snapshot_sha256") String snapshotSha256,
        @JsonProperty("files") List<SnapshotFile> files) {

    /**
     * Copies the files so the response cannot be mutated through the list.
     */
    public AuthoringSnapshotResponse {
        files = List.copyOf(files);
    }
}
