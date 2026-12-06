package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * A commit of the attempt branch shown in the version history of the editor.
 *
 * @param commitSha the commit sha
 * @param message the commit message
 * @param author the display name of the commit author
 * @param committedAt the instant the commit was created
 */
public record WorkspaceVersionResponse(@JsonProperty("commit_sha") String commitSha, String message,
        String author, @JsonProperty("committed_at") Instant committedAt) {
}
