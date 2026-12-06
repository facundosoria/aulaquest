package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * One streak or daily goal bonus already included in the closure totals. Consumers use it to
 * show which part of {@code resources.coins} and {@code resources.xp} came from a bonus; they
 * never add it on top of the totals.
 *
 * @param type bonus rule: {@code DAILY_GOAL}, {@code DAILY_STREAK} or {@code CHALLENGE_STREAK}
 * @param coins coins of the bonus, two decimal places
 * @param xp experience of the bonus
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"type", "coins", "xp"})
@SuppressWarnings("PMD.CommentSize")
public record ChallengeClosureBonus(
        @JsonProperty("type")
        String type,
        @JsonProperty("coins")
        BigDecimal coins,
        @JsonProperty("xp")
        int xp) {

    /** Decimal places of a coin amount on the wire. */
    private static final int COIN_SCALE = 2;

    /**
     * Builds a bonus from the whole coin and experience amounts stored for a claim.
     *
     * @param type bonus rule
     * @param coins whole coins of the bonus
     * @param xp experience of the bonus
     * @return the bonus with coins in wire scale
     */
    public static ChallengeClosureBonus of(String type, int coins, int xp) {
        return new ChallengeClosureBonus(type, BigDecimal.valueOf(coins).setScale(COIN_SCALE, RoundingMode.UNNECESSARY), xp);
    }

    /**
     * Tells whether the bonus grants nothing, so it is not worth a row in a history.
     *
     * @return true when both amounts are zero
     */
    public boolean grantsNothing() {
        return xp == 0 && (coins == null || coins.signum() == 0);
    }
}
