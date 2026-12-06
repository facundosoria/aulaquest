package ar.edu.utn.frc.tup.p4.sql.git;

/**
 * The answer found in a commit, ready to be frozen.
 * @param outcome what was found at the answer path
 * @param script the text of the script, empty unless the outcome is {@link SqlAnswerOutcome#PRESENT}
 * @param blobSha the Git blob id of the file, null unless the outcome is {@link SqlAnswerOutcome#PRESENT}
 */
@SuppressWarnings("PMD.CommentSize")
public record SqlAnswerRead(SqlAnswerOutcome outcome, String script, String blobSha) {

    /**
     * An answer that was not found or cannot be used.
     * @param outcome why it grades as empty
     * @return the read, with an empty script
     */
    public static SqlAnswerRead unusable(SqlAnswerOutcome outcome) {
        return new SqlAnswerRead(outcome, "", null);
    }
}
