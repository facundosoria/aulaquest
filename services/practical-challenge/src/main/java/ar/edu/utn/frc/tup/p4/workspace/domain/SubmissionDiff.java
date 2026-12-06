package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.util.List;

/**
 * The allowed file changes from the verified base to the submission.
 *
 * @param files the allowed changed files, in provider order
 * @param truncated whether GitHub stopped listing files at its cap
 */
public record SubmissionDiff(List<SubmissionFileChange> files, boolean truncated) {
}
