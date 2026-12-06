package ar.edu.utn.frc.tup.p4.sql.git;

/**
 * What was found at the answer path of the frozen commit. Anything but {@link #PRESENT} is an academic result: the
 * answer is graded as empty. An unreachable repository is not an outcome: nothing is frozen and the freeze is retried.
 */
@SuppressWarnings("PMD.CommentSize")
public enum SqlAnswerOutcome {

    /**
     * A readable text file inside the limits.
     */
    PRESENT,

    /**
     * No such file in the commit, or the attempt has no commit at all.
     */
    MISSING,

    /**
     * The file is longer than the script limit.
     */
    TOO_LARGE,

    /**
     * The file is not valid UTF-8 text.
     */
    NOT_TEXT,

    /**
     * The file is a Git LFS pointer, not the script.
     */
    LFS_POINTER,

    /**
     * The entry at the answer path is a symbolic link, which is never followed.
     */
    SYMLINK,

    /**
     * The entry at the answer path is a submodule, which is never read.
     */
    SUBMODULE
}
