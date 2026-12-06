package ar.edu.utn.frc.tup.p4.workspace.domain;

/** Change kind of one file between the verified base and the submission. */
public enum SubmissionFileChangeStatus {
    /** The file exists only in the submission. */
    ADDED,
    /** The file exists in both commits with different content. */
    MODIFIED,
    /** The file exists only in the starting commit. */
    REMOVED,
    /** The file moved from a previous path, which is reported as well. */
    RENAMED
}
