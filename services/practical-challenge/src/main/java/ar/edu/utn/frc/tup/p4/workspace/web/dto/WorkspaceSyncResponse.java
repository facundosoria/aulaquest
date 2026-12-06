package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Answer of a workspace save: the created commit, named like the submission
 * answer; only the sha and the branch, never a repository url.
 *
 * @param commitSha the sha of the created commit
 * @param branch the branch that received the commit
 * @param timestamp the instant the commit was created
 */
public record WorkspaceSyncResponse(@JsonProperty("commit_sha") String commitSha, String branch,
        Instant timestamp) {
}
