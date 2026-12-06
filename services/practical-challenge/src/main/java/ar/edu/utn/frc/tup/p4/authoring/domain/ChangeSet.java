package ar.edu.utn.frc.tup.p4.authoring.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/* Final content the LLM proposes for the files of a challenge workspace. */
public record ChangeSet(
        @JsonProperty("schema_version") int schemaVersion,
        @JsonProperty("request_id") String requestId,
        @JsonProperty("course_cohort_id") String courseCohortId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("base_revision") String baseRevision,
        @JsonProperty("snapshot_sha256") String snapshotSha256,
        @JsonProperty("summary") String summary,
        @JsonProperty("operations") List<ChangeSetOperation> operations) {

    /**
     * Copies operations so the list is immutable.
     */
    public ChangeSet {
        operations = immutable(operations);
    }

    private static List<ChangeSetOperation> immutable(List<ChangeSetOperation> operations) {
        return operations == null ? List.of() : List.copyOf(operations);
    }
}
