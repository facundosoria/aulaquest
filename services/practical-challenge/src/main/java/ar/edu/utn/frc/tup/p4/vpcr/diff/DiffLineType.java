package ar.edu.utn.frc.tup.p4.vpcr.diff;

/** Kind of a line in a unified diff hunk. */
public enum DiffLineType {
    /** Unchanged context. */
    CONTEXT,
    /** Added line. */
    ADD,
    /** Deleted line. */
    DELETE
}
