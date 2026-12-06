package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

/**
 * Expiration shape captured by a one-use bootstrap, before the credential is
 * issued. The bootstrap always keeps its own short finite lifetime; this mode
 * only decides the lifetime of the credential the exchange creates.
 */
public enum TeacherGitExpirationMode {

    /** A duration counted from the successful exchange. */
    DURATION,

    /** An absolute deadline resolved at bootstrap creation from a local calendar date. */
    DATE,

    /** No time-based expiration; the credential is revoked explicitly. */
    NEVER
}
