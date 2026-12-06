package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Authoritative life outcome status for a challenge attempt.
 *
 * <p>Remains {@link #PENDING} until Accounting confirms the net life effect
 * for the current academic result revision of the attempt.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AttemptLifeOutcomeStatus {
    /** Accounting has not yet confirmed the net life effect for the current result revision. */
    PENDING,
    /**
     * Historical closure confirmed before outcome versioning (V109): Accounting's net life effect
     * cannot be established. The academic result is final and must be shown without life data.
     */
    UNVERIFIED,
    /** Accounting confirmed that the attempt caused no net life loss (delta >= 0). */
    CONFIRMED_NO_LOSS,
    /** Accounting confirmed that the attempt caused a net life loss (delta < 0). */
    CONFIRMED_LOSS
}
