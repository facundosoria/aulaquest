package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Persistable auction states and the transitions defined so far.
 * Preparation edges follow the spike state diagram (US-8394);
 * OPEN to CANCELLED is DEC-014. The closing edges out of OPEN are
 * Task-8417: an expired auction without confirmed bids becomes
 * {@link #MARKED_DESERTED}, which is terminal, and one with at least one
 * confirmed bid moves to {@link #EVALUATING_WINNER}. The winner settlement
 * edges are Task-8418 (decision D2, charge first and then deliver):
 * {@link #EVALUATING_WINNER} to {@link #CONFIRMING_LEDGER} to
 * {@link #CREDITING_ITEM} to {@link #RELEASING_LOSERS}, and a failed charge or
 * delivery moves to {@link #FAILED_SETTLEMENT}. The edges of Task-8419 close
 * the cycle: {@link #RELEASING_LOSERS} to {@link #CLOSED} once every step is
 * confirmed, and the administrator's decision on a {@link #FAILED_SETTLEMENT}
 * (decision D2.4): a retry goes back to the step that failed, a cancellation
 * releases every hold through {@link #RELEASING_LOSERS} and ends in
 * {@link #CANCELLED}. An archived cohort (GitHub #357, Task #14266) cancels
 * a settling auction whose winner charge did not win straight from
 * {@link #EVALUATING_WINNER}, {@link #CONFIRMING_LEDGER} or
 * {@link #FAILED_SETTLEMENT}.
 */
public enum AuctionStatus {

    /** Editable preparation before opening. */
    DRAFT,
    /** Prepared for a future opening. */
    SCHEDULED,
    /** Open for bidding during its time window. */
    OPEN,
    /** Cancelled before or after opening. */
    CANCELLED,
    /** Ended without confirmed bids; terminal. */
    MARKED_DESERTED,
    /** Evaluating the winning bid. */
    EVALUATING_WINNER,
    /** Crediting the prize to the winner. */
    CREDITING_ITEM,
    /** Confirming the winner's ledger debit. */
    CONFIRMING_LEDGER,
    /** Releasing the losing bidders' holds. */
    RELEASING_LOSERS,
    /** Settlement finished. */
    CLOSED,
    /** Settlement needs recovery. */
    FAILED_SETTLEMENT;

    /**
     * Defined transition table: each state mapped to the states it may move to.
     */
    private static final Map<AuctionStatus, Set<AuctionStatus>> VALID_TRANSITIONS;

    static {
        Map<AuctionStatus, Set<AuctionStatus>> transitions = new EnumMap<>(AuctionStatus.class);
        transitions.put(DRAFT, EnumSet.of(SCHEDULED, OPEN, CANCELLED));
        transitions.put(SCHEDULED, EnumSet.of(OPEN, CANCELLED));
        transitions.put(OPEN, EnumSet.of(CANCELLED, MARKED_DESERTED, EVALUATING_WINNER));
        transitions.put(EVALUATING_WINNER, EnumSet.of(CONFIRMING_LEDGER, CANCELLED));
        transitions.put(CONFIRMING_LEDGER, EnumSet.of(CREDITING_ITEM, FAILED_SETTLEMENT, CANCELLED));
        transitions.put(CREDITING_ITEM, EnumSet.of(RELEASING_LOSERS, FAILED_SETTLEMENT));
        transitions.put(RELEASING_LOSERS, EnumSet.of(CLOSED, CANCELLED));
        transitions.put(FAILED_SETTLEMENT, EnumSet.of(CONFIRMING_LEDGER, CREDITING_ITEM, RELEASING_LOSERS, CANCELLED));
        VALID_TRANSITIONS = Collections.unmodifiableMap(transitions);
    }

    /**
     * Indicates whether moving from this state to the given target is defined.
     *
     * @param target candidate destination state; a null target is never allowed
     * @return true when the ordered pair belongs to the transition table
     */
    public boolean canTransitionTo(AuctionStatus target) {
        return target != null && VALID_TRANSITIONS.getOrDefault(this, Collections.emptySet()).contains(target);
    }

    /**
     * Indicates whether the auction has not opened yet, so no bids or holds can exist.
     *
     * @return true only for {@link #DRAFT} and {@link #SCHEDULED}
     */
    public boolean isBeforeOpening() {
        return this == DRAFT || this == SCHEDULED;
    }
}
