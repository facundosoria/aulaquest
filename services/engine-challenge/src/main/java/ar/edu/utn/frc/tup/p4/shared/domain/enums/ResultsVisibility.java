package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import java.time.Instant;

/**
 * When the student sees the score and the verdict (G09-HU37, applied in G09-HU45).
 */
public enum ResultsVisibility {
    /** As soon as the attempt is corrected. */
    ON_CORRECTION,
    /** After the challenge closes. */
    AFTER_CLOSE,
    /** Visible as soon as the attempt is graded, also in an exam node. */
    IMMEDIATE;

    /**
     * Determines whether corrected academic outcomes may be disclosed to a student.
     *
     * @param closesAt configured close time, absent when the challenge never closes
     * @param now current instant
     * @return whether the disclosure time has arrived
     */
    public boolean isVisibleAt(Instant closesAt, Instant now) {
        return this != AFTER_CLOSE || closesAt != null && !now.isBefore(closesAt);
    }
}
