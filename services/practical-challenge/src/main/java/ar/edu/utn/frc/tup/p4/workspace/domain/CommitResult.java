package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.time.Instant;

/**
 * Result of committing editor files to a branch.
 *
 * @param commitSha the sha of the created commit
 * @param branch the branch that received the commit
 * @param committedAt the instant the commit was created
 */
public record CommitResult(String commitSha, String branch, Instant committedAt) {
}
