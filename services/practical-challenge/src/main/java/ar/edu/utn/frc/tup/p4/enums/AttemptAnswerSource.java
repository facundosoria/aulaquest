package ar.edu.utn.frc.tup.p4.enums;

/**
 * Where the official answer of an attempt lives. It is decided when the attempt is created and never changes, so an
 * attempt never has two editable official answers.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AttemptAnswerSource {

    /**
     * The answer is stored in the attempt row and edited through the inline endpoints.
     */
    INLINE,

    /**
     * The answer is a file of the student Git repository, frozen at a commit.
     */
    GIT
}
