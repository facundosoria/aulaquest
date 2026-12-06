package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

/** Result of checking late-arriving events against an unexplained sequence gap. */
@SuppressWarnings("PMD.CommentSize")
public enum ReconciliationOutcome {

    /** The late events fill the whole range and keep the hash chain intact. */
    RECOVERED,

    /** The late events are intact but fill only part of the range; the gap stays unexplained. */
    PARTIAL,

    /** A hash of the late events is wrong or does not link to its neighbours; the gap stays unexplained. */
    REJECTED_ALTERED
}
