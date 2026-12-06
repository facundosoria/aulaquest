package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.math.BigDecimal;
import java.util.List;

/**
 * Resources that consumers credit or debit when an attempt closes. Amounts
 * belong to this attempt only: they are deltas, never balances.
 *
 * @param coins coins granted by the attempt, bonuses included
 * @param xp experience granted by the attempt, bonuses included
 * @param addLive whether the student gains a life
 * @param subtractLive whether the student loses a life
 * @param activeItem item instance identifiers consumed during the attempt; empty, never null
 * @param bonuses part of {@code coins} and {@code xp} that came from daily goal and streak
 *     bonuses; a breakdown of the totals, never an extra amount; empty, never null
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"coins", "xp", "add_live", "subtract_live", "active_item", "bonuses"})
@SuppressWarnings("PMD.CommentSize")
public record ChallengeClosureResources(
        @JsonProperty("coins")
        BigDecimal coins,
        @JsonProperty("xp")
        int xp,
        @JsonProperty("add_live")
        boolean addLive,
        @JsonProperty("subtract_live")
        boolean subtractLive,
        @JsonProperty("active_item")
        List<String> activeItem,
        @JsonProperty("bonuses")
        List<ChallengeClosureBonus> bonuses) {

    /** Keeps the bonus list present and immutable. */
    public ChallengeClosureResources {
        bonuses = bonuses == null ? List.of() : List.copyOf(bonuses);
    }

    /**
     * Builds resources without any bonus.
     *
     * @param grantedCoins coins granted by the attempt
     * @param grantedXp experience granted by the attempt
     * @param gainsLife whether the student gains a life
     * @param losesLife whether the student loses a life
     * @param usedItems item instance identifiers consumed during the attempt
     */
    public ChallengeClosureResources(BigDecimal grantedCoins, int grantedXp, boolean gainsLife,
            boolean losesLife, List<String> usedItems) {
        this(grantedCoins, grantedXp, gainsLife, losesLife, usedItems, List.of());
    }
}
