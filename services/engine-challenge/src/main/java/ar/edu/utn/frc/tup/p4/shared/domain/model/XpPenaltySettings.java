package ar.edu.utn.frc.tup.p4.shared.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Retry XP penalty policy frozen in the reward parameters snapshot when an attempt opens.
 *
 * @param enabled whether the penalty applies
 * @param perRetryPercent percent removed per earlier failed attempt
 * @param perLifeLostPercent percent removed per confirmed lost life
 * @param perRecoveryPercent percent removed per recovery the series required
 * @param maxPercent top of the total penalty
 */
@SuppressWarnings("PMD.CommentSize")
public record XpPenaltySettings(
        @JsonProperty("enabled")
        boolean enabled,
        @JsonProperty("perRetryPercent")
        int perRetryPercent,
        @JsonProperty("perLifeLostPercent")
        int perLifeLostPercent,
        @JsonProperty("perRecoveryPercent")
        int perRecoveryPercent,
        @JsonProperty("maxPercent")
        int maxPercent) {

    /** Largest accepted percentage. */
    private static final int MAX_PERCENTAGE = 100;

    /** Rejects a percentage outside 0..100. */
    @JsonCreator
    public XpPenaltySettings {
        for (int value : new int[] {perRetryPercent, perLifeLostPercent, perRecoveryPercent, maxPercent}) {
            if (value < 0 || value > MAX_PERCENTAGE) {
                throw new IllegalArgumentException("Penalty percentages must be between 0 and 100, came " + value);
            }
        }
    }

    /** The policy that applies no penalty.
     * @return disabled settings
     */
    public static XpPenaltySettings disabled() {
        return new XpPenaltySettings(false, 0, 0, 0, 0);
    }
}
