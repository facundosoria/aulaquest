package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

/** Kind of a gap of the evidence of a session (CON-108 {@code GAP_VERDICT.kind}). */
public enum GapKind {

    /** A missing range of client {@code seq} values (ING-006). */
    SEQ_GAP,

    /** A heartbeat silence beyond three heartbeat intervals (ING-006, CON-204). */
    HEARTBEAT_GAP
}
