package ar.edu.utn.frc.tup.p4.composition.domain;

/** What a task of a component does. The server resolves the command from the technology and this kind. */
@SuppressWarnings("PMD.CommentSize")
public enum TaskKind {

    /** Compiles or bundles the component. */
    BUILD,

    /** Starts the component. */
    RUN,

    /** Runs the tests of the component. */
    TEST
}
