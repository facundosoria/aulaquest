package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Typed vocabulary of the hold release reasons Mercado sends in
 * {@code HOLD_RELEASE_REQUESTED} (US-5193 T08; DEC-009). Direct purchases
 * use {@link #PURCHASE_NOT_COMPLETED} on both cancellation and expiration;
 * auctions use {@link #AUCTION_LOST}, {@link #AUCTION_CANCELLED} and, when the
 * student withdraws a confirmed bid, {@link #AUCTION_BID_WITHDRAWN} (US-8395,
 * Task-8413).
 * {@link #COLLECTIVE_LATE_CONTRIBUTION} releases a collective goal hold
 * that arrived after its goal closed (US-9473 T04; DEC-029 D25). It is
 * Mercado's proposal in Q-026 #7, which Accounting does not accept yet.
 */
public enum BankHoldReleaseReason {

    /**
     * The hold was released because the auction it backed was lost.
     */
    AUCTION_LOST,

    /**
     * The hold was released because the auction it backed was cancelled.
     */
    AUCTION_CANCELLED,

    /**
     * The hold was released because the student voluntarily withdrew the
     * confirmed bid that it backed (US-8395, Task-8413).
     */
    AUCTION_BID_WITHDRAWN,

    /**
     * The hold was released because the purchase it backed was not
     * completed (used in cancellation and expiration).
     */
    PURCHASE_NOT_COMPLETED,

    /**
     * The hold was released because the collective goal it backed did not
     * reach its target amount before the deadline (US-9475 T02, D18).
     */
    COLLECTIVE_GOAL_NOT_REACHED,

    /**
     * The hold was released because the collective goal it backed was
     * cancelled by the professor (US-9475 T02/T06, D11, D18).
     */
    COLLECTIVE_CANCELLED,

    /**
     * The hold was released because it backed a collective goal
     * contribution whose hold arrived after the goal closed (D25): it is
     * never charged.
     */
    COLLECTIVE_LATE_CONTRIBUTION;

    /**
     * Index of every canonical wire code, keyed by its normalized form.
     */
    private static final Map<String, BankHoldReleaseReason> WIRE_INDEX = buildWireIndex();

    /**
     * Tolerant reader turning a wire release-reason string into an
     * optional typed constant. Trims surrounding whitespace and uppercases
     * (using {@link Locale#ROOT}) before matching a constant's canonical name;
     * a null, blank, or unrecognized value yields {@link Optional#empty()}.
     *
     * @param wireCode raw wire string from the release request or query
     * @return an {@link Optional} containing the matched constant, or empty
     *         when unresolved
     */
    public static Optional<BankHoldReleaseReason> fromWireCode(String wireCode) {
        if (wireCode == null || wireCode.isBlank()) {
            return Optional.empty();
        }
        String normalized = wireCode.trim().toUpperCase(Locale.ROOT);
        return Optional.ofNullable(WIRE_INDEX.get(normalized));
    }

    /**
     * Builds the wire-code index from every canonical constant's name.
     *
     * @return map from normalized wire spelling to its constant
     */
    private static Map<String, BankHoldReleaseReason> buildWireIndex() {
        return Arrays.stream(values())
                .collect(Collectors.toUnmodifiableMap(Enum::name, Function.identity()));
    }
}
