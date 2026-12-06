package ar.edu.utn.frc.tup.p4.sql.git;

import java.util.UUID;

/**
 * What a new SQL attempt pins when its answer lives in Git.
 * @param gradingVersionId the grading version, with the answer key, pinned to the attempt
 * @param answerPath the repository path of the answer, fixed by that version
 */
@SuppressWarnings("PMD.CommentSize")
public record SqlGitBinding(UUID gradingVersionId, String answerPath) {
}
