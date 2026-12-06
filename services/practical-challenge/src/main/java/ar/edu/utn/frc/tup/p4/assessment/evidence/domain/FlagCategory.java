package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

/**
 * How a flag is presented to the professor. Only {@link #REVIEW_SIGNAL} describes the student's
 * behavior; the other two describe how much the evidence can be trusted or how the capture ran,
 * and are never a reason to look at the student with suspicion.
 */
@SuppressWarnings("PMD.CommentSize")
public enum FlagCategory {
    /** Behavior worth a look: a paste from outside the editor, code that never went through it. */
    REVIEW_SIGNAL,
    /** The evidence itself may be incomplete or altered; says nothing about the student. */
    EVIDENCE_INTEGRITY,
    /** Connection, clock or device context that explains a hole in the timeline. */
    TECHNICAL_NOTE
}
