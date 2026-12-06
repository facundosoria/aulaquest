package ar.edu.utn.frc.tup.p4.assessment.git.domain;

/**
 * One ref update declared by a push, read for information only (GIT-008). The new
 * sha is what the branch head becomes when the push is accepted, so it feeds the
 * head reconciliation of the delivery branch.
 *
 * @param refName the full ref name, for example {@code refs/heads/main}
 * @param oldSha the sha the ref had, all zeroes when it is created
 * @param newSha the sha the ref becomes, all zeroes when it is deleted
 * @param kind the shape of the update
 */
@SuppressWarnings("PMD.CommentSize")
public record RefUpdate(String refName, String oldSha, String newSha, RefUpdateKind kind) {
}
