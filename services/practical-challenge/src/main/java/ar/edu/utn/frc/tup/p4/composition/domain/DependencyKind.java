package ar.edu.utn.frc.tup.p4.composition.domain;

/** Why a component depends on another one. */
@SuppressWarnings("PMD.CommentSize")
public enum DependencyKind {

    /** The dependent starts after the target is ready. */
    START_AFTER,

    /** The dependent calls the HTTP API of the target through a proxy prefix. */
    HTTP_API
}
