package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * A commit object prepared by the provider without moving its branch yet. The
 * caller can persist the candidate sha before the compare-and-swap ref update.
 *
 * @param commitSha the prepared immutable commit
 * @param baseSha the commit the prepared commit was based on
 */
public record PreparedCommit(String commitSha, String baseSha) {
}
