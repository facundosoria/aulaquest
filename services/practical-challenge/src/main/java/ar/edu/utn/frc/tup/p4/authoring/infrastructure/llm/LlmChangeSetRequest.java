package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Exact body of the durable change set request sent to the LLM service.
 * @param challengeId the challenge id
 * @param baseRevision the pinned challenge revision
 * @param snapshotSha256 the canonical snapshot hash
 * @param instruction the professor instruction
 * @param snapshot the snapshot files sent to the LLM
 */
public record LlmChangeSetRequest(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("base_revision") String baseRevision,
        @JsonProperty("snapshot_sha256") String snapshotSha256,
        @JsonProperty("instruction") String instruction,
        @JsonProperty("snapshot") List<SnapshotFile> snapshot) {

    /**
     * Copies the snapshot so the request cannot be mutated through the list.
     */
    public LlmChangeSetRequest {
        snapshot = List.copyOf(snapshot);
    }
}
