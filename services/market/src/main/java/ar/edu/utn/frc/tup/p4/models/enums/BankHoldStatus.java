package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Typed vocabulary of the hold statuses returned by Banco's reconciliation
 * endpoint ({@code GET /api/accounting/holds/{holdId}} →
 * {@code CoinHoldStatusResponseDto.status}). Provides a tolerant reader
 * ({@link #fromWireCode(String)}) that normalizes Banco's wire string into
 * one of these constants.
 */
public enum BankHoldStatus {

    /**
     * The hold is open on Banco's side; funds remain reserved.
     */
    PENDING,

    /**
     * The hold has been committed and the funds movement is final.
     */
    COMMITTED,

    /**
     * The hold was released; the reserved funds are freed back to the
     * student. Also covers an expired hold: Banco has no separate expired
     * status, an expiration is a {@code RELEASED} status with
     * {@code releaseReason = TTL_EXPIRED}.
     */
    RELEASED,

    /**
     * Mercado-side sentinel, never sent by Banco; callers must log and must
     * not treat it as a real hold state.
     */
    UNKNOWN;

    /**
     * Index of every canonical wire code, keyed by its normalized form.
     * {@link #UNKNOWN} is deliberately excluded so it can never be resolved
     * as if it were a real Banco wire value.
     */
    private static final Map<String, BankHoldStatus> WIRE_INDEX = buildWireIndex();

    /**
     * Tolerant reader turning Banco's wire status string into a typed
     * constant. Trims surrounding whitespace and uppercases (using
     * {@link Locale#ROOT}) before matching a constant's canonical name; a
     * null, blank, or unrecognized value falls back to {@link #UNKNOWN}.
     * Never throws and performs no logging; the caller decides whether and
     * how to log an {@link #UNKNOWN} resolution.
     *
     * @param wireCode raw wire string from Banco's reconciliation response
     * @return the matching constant, or {@link #UNKNOWN} when unresolved
     */
    public static BankHoldStatus fromWireCode(String wireCode) {
        if (wireCode == null || wireCode.isBlank()) {
            return UNKNOWN;
        }
        String normalized = wireCode.trim().toUpperCase(Locale.ROOT);
        return WIRE_INDEX.getOrDefault(normalized, UNKNOWN);
    }

    /**
     * Builds the wire-code index from every canonical constant's name,
     * excluding {@link #UNKNOWN}.
     *
     * @return map from normalized wire spelling to its constant
     */
    private static Map<String, BankHoldStatus> buildWireIndex() {
        return Arrays.stream(values())
                .filter(status -> status != UNKNOWN)
                .collect(Collectors.toUnmodifiableMap(Enum::name, Function.identity()));
    }
}
