package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * Lifecycle of a template write operation.
 */
@SuppressWarnings("PMD.CommentSize")
public enum TemplateVersionState {

    /** Durable write intention; it blocks every other write of the same challenge. */
    PENDING,

    /** Every journaled change was applied upstream; the full actual map is immutable. */
    ACCEPTED,

    /** A definitive upstream outcome applied only some journaled changes; the actual map is immutable. */
    PARTIAL,

    /** A definitive outcome applied no journaled change; it consumes no version sequence. */
    FAILED
}
