package ar.edu.utn.frc.tup.p4.workspace.validation.application;

/**
 * How the static validation of the template takes part in the certification. It is an enum, not a boolean, like
 * the authorization and multi-organization modes: a boolean could not express the observation stage.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ValidationMode {

    /** The validation does not run and the certification behaves as it always did. */
    OFF,

    /** The validation runs, is stored and exposed, but never changes the certification. */
    SHADOW,

    /** An ERROR of the validation prevents the certification of the commit. */
    ON
}
