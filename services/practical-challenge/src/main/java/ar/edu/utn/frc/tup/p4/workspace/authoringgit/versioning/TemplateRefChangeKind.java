package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * Kind of one journaled ref change.
 */
public enum TemplateRefChangeKind {

    /** The branch did not exist and is created. */
    CREATE,

    /** An existing branch moves to a new commit. */
    UPDATE,

    /** An existing branch is deleted. */
    DELETE,

    /**
     * A web authoring commit will produce a new commit object; its resulting sha
     * is unknown until the provider prepares the commit and the candidate is
     * recorded before the ref update.
     */
    CONTENT
}
