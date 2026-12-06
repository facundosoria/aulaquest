package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.util.Objects;

/**
 * A gap together with its status derived at read time.
 *
 * @param gap detection fact
 * @param status status derived from its reconciliations
 */
public record TrackedGap(AssessmentGap gap, GapStatus status) {

    /** Validates the required fields. */
    public TrackedGap {
        Objects.requireNonNull(gap, "gap is required");
        Objects.requireNonNull(status, "status is required");
    }
}
