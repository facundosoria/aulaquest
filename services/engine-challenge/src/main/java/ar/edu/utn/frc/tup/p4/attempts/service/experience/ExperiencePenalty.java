package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ModifierDetails;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.PenaltyHistory;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.RetryPenaltyPolicy;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import java.math.BigDecimal;

/**
 * Retry penalty step (D9): retries, lives lost, then recoveries take
 * shares of one base up to the maximum. Each delta is a difference of
 * rounded cumulative totals, so they add up to the global formula.
 */
final class ExperiencePenalty {

    /** One hundred, the percent base. */
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private ExperiencePenalty() {
    }

    /** Records the penalty components on the ledger.
     * @param ledger ledger of the challenge award, after items and the cap
     * @param base challenge XP the penalty is a percentage of
     * @param policy frozen penalty policy
     * @param history frozen counted facts
     */
    static void apply(ExperienceLedger ledger, Xp base, RetryPenaltyPolicy policy, PenaltyHistory history) {
        if (policy == null || !policy.enabled() || history == null) {
            return;
        }
        int max = policy.max().value().intValue();
        int used = component(ledger, base, ExperienceBreakdown.RETRY_PENALTY, history.failures(),
                policy.perRetry().value().intValue(), max, 0);
        used = component(ledger, base, ExperienceBreakdown.LIFE_LOSS_PENALTY, history.livesLost(),
                policy.perLifeLost().value().intValue(), max, used);
        component(ledger, base, ExperienceBreakdown.RECOVERY_PENALTY, history.recoveries(),
                policy.perRecovery().value().intValue(), max, used);
    }

    // Returns the cumulative percentage after this component.
    private static int component(ExperienceLedger ledger, Xp base, String type, int occurrences, int perFact,
            int max, int used) {
        if (occurrences <= 0) {
            return used;
        }
        long requested = (long) occurrences * perFact;
        int applied = (int) Math.min(requested, max - used);
        int total = used + applied;
        Xp delta = share(base, used).minus(share(base, total));
        ledger.add(type, delta, ModifierDetails.penalty(
                new ModifierDetails.PenaltyShare(occurrences, applied, applied < requested)));
        return total;
    }

    /** Rounded part of the base a cumulative percentage removes.
     * @param base challenge XP
     * @param percent cumulative percentage
     * @return rounded points, HALF_UP
     */
    static Xp share(Xp base, int percent) {
        return Xp.rounded(BigDecimal.valueOf(base.points()).multiply(BigDecimal.valueOf(percent))
                .divide(ONE_HUNDRED));
    }
}
