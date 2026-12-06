package ar.edu.utn.frc.tup.p4.vpcr.diff;

/** Status of a file in a review diff. */
public enum DiffStatus {
    /** File was added. */
    ADDED,
    /** File was deleted. */
    DELETED,
    /** File was modified. */
    MODIFIED,
    /** File was unchanged. */
    UNCHANGED
}
