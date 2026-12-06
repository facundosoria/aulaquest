package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.time.Instant;

/**
 * Summary of a commit shown in the commit history of a branch.
 *
 * @param sha the commit sha
 * @param message the commit message
 * @param authorName the display name of the commit author
 * @param committedAt the instant the commit was created
 */
public record CommitSummary(String sha, String message, String authorName, Instant committedAt) {
}
