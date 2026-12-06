package ar.edu.utn.frc.tup.p4.refactoring.domain;

/**
 * State of the run of the hidden regression suite and the static analyzer
 * against the starter of a refactoring challenge.
 */
@SuppressWarnings("PMD.CommentSize")
public enum BaselineStatus {

    /** The run was requested and its answer has not arrived yet. */
    PENDING,

    /** The starter compiles, every regression test passes and the metrics exist. */
    READY,

    /** The starter suite is not usable as a baseline (test failure, skipped test or no metrics). */
    INVALID,

    /** The run could not be completed (compile error, timeout, sandbox failure). */
    FAILED
}
