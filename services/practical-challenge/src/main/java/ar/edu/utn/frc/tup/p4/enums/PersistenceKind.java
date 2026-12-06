package ar.edu.utn.frc.tup.p4.enums;

/**
 * The application persistence a Java challenge is built with. It is a capability of the challenge, not a framework
 * and not a service: H2 runs inside the student's Java process. It is unrelated to the SQL query challenge type,
 * whose H2 lives in the grading engine. Constant names are persisted and a stable contract.
 */
@SuppressWarnings("PMD.CommentSize")
public enum PersistenceKind {

    /** An in-process H2 database in memory. */
    H2
}
