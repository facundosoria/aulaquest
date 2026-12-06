package ar.edu.utn.frc.tup.p4.authoring.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One file operation proposed by the LLM inside a change set.
 * @param operation kind of file change
 * @param path normalized repository relative path
 * @param beforeSha256 hash in the snapshot, null for CREATE
 * @param afterContent final content, null for DELETE
 */
public record ChangeSetOperation(
        @JsonProperty("operation") Operation operation,
        @JsonProperty("path") String path,
        @JsonProperty("before_sha256") String beforeSha256,
        @JsonProperty("after_content") String afterContent) {

    /**
     * Kind of file change a change set may request.
     */
    public enum Operation {

        /** Creates a file that does not exist in the snapshot. */
        CREATE,

        /** Replaces a file that exists in the snapshot. */
        MODIFY,

        /** Removes a file that exists in the snapshot. */
        DELETE
    }
}
