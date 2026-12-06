package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.experience.PenaltyHistory;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Percent;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.RetryPenaltyPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.domain.model.XpPenaltySettings;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptXpPenaltySourceEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptXpPenaltySourceRepository;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/** Reads the retry penalty policy and facts an attempt froze at opening (D5). */
@Component
public class FrozenRetryPenalty {

    /** Frozen sources. */
    private final AttemptXpPenaltySourceRepository sources;

    /** Creates the reader.
     * @param sourceRepository frozen sources
     */
    public FrozenRetryPenalty(AttemptXpPenaltySourceRepository sourceRepository) {
        sources = sourceRepository;
    }

    /** Policy of an attempt; a legacy attempt froze no facts and pays nothing.
     * @param attempt attempt being rewarded
     * @param parameters frozen reward parameters
     * @return the policy, disabled unless enabled and frozen
     */
    public RetryPenaltyPolicy policy(AttemptEntity attempt, AttemptRewardParametersSnapshot parameters) {
        XpPenaltySettings settings = parameters.xpPenalty();
        if (!settings.enabled() || !Boolean.TRUE.equals(attempt.getXpPenaltySourcesFrozen())) {
            return RetryPenaltyPolicy.disabled();
        }
        return new RetryPenaltyPolicy(true, percent(settings.perRetryPercent()),
                percent(settings.perLifeLostPercent()), percent(settings.perRecoveryPercent()),
                percent(settings.maxPercent()));
    }

    /** Counts of the facts an attempt froze.
     * @param attempt attempt being rewarded
     * @return failures, confirmed lost lives and recoveries
     */
    public PenaltyHistory history(AttemptEntity attempt) {
        if (!Boolean.TRUE.equals(attempt.getXpPenaltySourcesFrozen())) {
            return PenaltyHistory.none();
        }
        int failures = 0;
        int livesLost = 0;
        int recoveries = 0;
        for (AttemptXpPenaltySourceEntity source : sources.findByAttemptIdOrderByKindAscPositionAsc(attempt.getId())) {
            if (AttemptXpPenaltySourceEntity.RECOVERY.equals(source.getKind())) {
                recoveries++;
            } else {
                failures++;
                livesLost += Boolean.TRUE.equals(source.getLifeLost()) ? 1 : 0;
            }
        }
        return new PenaltyHistory(failures, livesLost, recoveries);
    }

    private static Percent percent(int value) {
        return Percent.of(BigDecimal.valueOf(value));
    }
}
