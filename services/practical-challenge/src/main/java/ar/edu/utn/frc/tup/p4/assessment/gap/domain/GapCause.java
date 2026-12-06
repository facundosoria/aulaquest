package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

/** Why a gap was recorded, kept with the detection fact for the timeline (TML-011). */
public enum GapCause {

    /** Client events with these {@code seq} values were never received. */
    MISSING_SEQ_RANGE,

    /** No signal of the app arrived for at least three heartbeat intervals. */
    HEARTBEAT_SILENCE
}
