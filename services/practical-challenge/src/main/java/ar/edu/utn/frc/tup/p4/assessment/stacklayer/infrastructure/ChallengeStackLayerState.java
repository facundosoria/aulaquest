package ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure;

/**
 * Where the toolchain layer build of a challenge's current commit stands.
 */
public enum ChallengeStackLayerState {

    /** A worker holds the build until its lease ends. */
    BUILDING,

    /** The layers of the commit are published. */
    READY,

    /** The last build of the commit failed. */
    FAILED
}
