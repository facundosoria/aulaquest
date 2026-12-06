package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity;

/**
 * Closed, non-secret reason of a refused or failed teacher Git operation. Raw
 * upstream messages are never stored here.
 */
public enum TeacherGitActivityReason {

    /** The credential is read-only for a write operation. */
    READ_ONLY,

    /** The credential deadline has passed. */
    EXPIRED,

    /** The credential was revoked. */
    REVOKED,

    /** The owner no longer has the challenge access the credential requires. */
    CHALLENGE_ACCESS_DENIED,

    /** The credential was presented for a different repository. */
    REPOSITORY_MISMATCH,

    /** The credential was presented for a different challenge. */
    WRONG_CHALLENGE,

    /** Git ref policy refused the update. */
    REF_POLICY,

    /** The pre-receive validation refused the push. */
    PRE_RECEIVE,

    /** The ref update lost its compare-and-swap check. */
    CAS_CONFLICT,

    /** The Git protocol request was malformed. */
    INVALID_PROTOCOL,

    /** The upstream Git service failed. */
    UPSTREAM,

    /** The operation was interrupted while streaming. */
    INTERRUPTED,

    /** The server could not verify whether the operation was accepted. */
    UNVERIFIED_RESULT
}
