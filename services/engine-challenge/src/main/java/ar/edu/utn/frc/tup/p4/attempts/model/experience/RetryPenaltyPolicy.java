package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import java.util.Objects;

/** Retry penalty configuration of one cohort, frozen when the attempt opened.
 * @param enabled whether the penalty applies
 * @param perRetry penalty of a retry
 * @param perLifeLost penalty of a lost life
 * @param perRecovery penalty of a recovery
 * @param max top of the total penalty
 */
public record RetryPenaltyPolicy(boolean enabled, Percent perRetry, Percent perLifeLost, Percent perRecovery,
                                 Percent max) {

    /** Rejects an incomplete policy instead of guessing a percentage. */
    public RetryPenaltyPolicy {
        Objects.requireNonNull(perRetry, "perRetry");
        Objects.requireNonNull(perLifeLost, "perLifeLost");
        Objects.requireNonNull(perRecovery, "perRecovery");
        Objects.requireNonNull(max, "max");
    }

    /** A policy that applies no penalty.
     * @return the disabled policy
     */
    public static RetryPenaltyPolicy disabled() {
        return new RetryPenaltyPolicy(false, Percent.ZERO, Percent.ZERO, Percent.ZERO, Percent.ZERO);
    }
}
