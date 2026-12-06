package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.UUID;

/**
 * Identity of one attempt outcome of a recalculation (V128).
 *
 * @param recalculationId the recalculation that processed the attempt
 * @param attemptId the attempt
 */
@Embeddable
public record GradingRecalculationItemKey(
        @Column(name = "recalculation_id", nullable = false, updatable = false) UUID recalculationId,
        @Column(name = "attempt_id", nullable = false, updatable = false,
                length = GradingRecalculationItemKey.ATTEMPT_ID_LENGTH) String attemptId) {

    /** Column length of the attempt identifier. */
    static final int ATTEMPT_ID_LENGTH = 36;
}
