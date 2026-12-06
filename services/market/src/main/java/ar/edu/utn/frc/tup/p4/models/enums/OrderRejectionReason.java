package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Typed vocabulary of the reasons a life-purchase order can be rejected.
 * Provides a tolerant reader ({@link #fromWireCode(String)}) that normalizes
 * an external wire string into one of these constants, regardless of the
 * origin (async event, synchronous validation, or saga terminal event) that
 * produced it.
 */
public enum OrderRejectionReason {

    /**
     * Student already holds the maximum number of lives allowed for the
     * course (PAR-12). PENDING agreement with Banco/Grupo 12 on the frozen
     * wire spelling; the flujo document currently uses
     * {@code MAX_LIVES_REACHED}, registered here as an alias.
     */
    LIFE_CAP_REACHED("MAX_LIVES_REACHED"),

    /**
     * Hold rejected because the student does not have enough coin balance.
     * The real Accounting contract uses {@code INSUFFICIENT_BALANCE},
     * registered here as an alias; {@code INSUFFICIENT_FUNDS} is kept too
     * since existing tests/mocks already use that spelling.
     */
    INSUFFICIENT_FUNDS("INSUFFICIENT_BALANCE"),

    /**
     * Account for the given student and course does not exist in Accounting
     * (DEC-009).
     */
    ACCOUNT_NOT_FOUND,

    /**
     * Student's account is currently inactive in Accounting (DEC-009).
     */
    ACCOUNT_INACTIVE,

    /**
     * A hold has already been created for this canonical orderId (DEC-009).
     */
    HOLD_ALREADY_EXISTS,

    /**
     * Specified hold could not be found by Accounting (DEC-009).
     */
    HOLD_NOT_FOUND,

    /**
     * Current hold state in Accounting does not allow this operation
     * (DEC-009).
     */
    INVALID_HOLD_STATE,

    /**
     * Requested hold amount is invalid (zero, negative or scale error)
     * (DEC-009).
     */
    INVALID_AMOUNT,

    /**
     * Order type provided is unrecognized or not supported (DEC-009).
     */
    INVALID_ORDER_TYPE,

    /**
     * Specified hold time-to-live is invalid or out of allowed range
     * (DEC-009).
     */
    INVALID_TTL,

    /**
     * Command envelope or payload is malformed according to Accounting schema
     * (DEC-009).
     */
    MALFORMED_COMMAND,

    /**
     * Generic fallback used for a null, blank, or unrecognized wire code.
     */
    PROVISION_FAILED,

    /**
     * AI credits pool closed or exhausted (T4).
     */
    AI_CREDITS_UNAVAILABLE("CAPACITY_POOL_CLOSED", "INSUFFICIENT_CAPACITY");

    /**
     * Index of every constant's canonical name and aliases, keyed by their
     * normalized form.
     */
    private static final Map<String, OrderRejectionReason> WIRE_INDEX = buildWireIndex();

    /**
     * Additional wire spellings this constant also resolves from, besides
     * its own name.
     */
    private final List<String> wireAliases;

    /**
     * Declares a constant with zero or more additional wire spellings.
     *
     * @param additionalWireCodes extra wire spellings resolving to this
     *                            constant
     */
    OrderRejectionReason(String... additionalWireCodes) {
        this.wireAliases = List.of(additionalWireCodes);
    }

    /**
     * Tolerant reader turning an external wire string into a typed reason.
     * Trims surrounding whitespace and uppercases before matching a
     * constant's canonical name or alias; a null, blank, or unrecognized
     * value falls back to {@link #PROVISION_FAILED}.
     *
     * @param wireCode raw wire string from any origin
     * @return the matching constant, or {@link #PROVISION_FAILED} when
     *         unresolved
     */
    public static OrderRejectionReason fromWireCode(String wireCode) {
        if (wireCode == null || wireCode.isBlank()) {
            return PROVISION_FAILED;
        }
        String normalized = wireCode.trim().toUpperCase(Locale.ROOT);
        return WIRE_INDEX.getOrDefault(normalized, PROVISION_FAILED);
    }

    /**
     * Builds the wire-code index from every constant's canonical name and
     * declared aliases. Class loading fails fast (the collector rejects
     * duplicate keys) if two constants declare a duplicate spelling.
     *
     * @return map from normalized wire spelling to its constant
     */
    private static Map<String, OrderRejectionReason> buildWireIndex() {
        return Arrays.stream(values())
                .flatMap(reason -> Stream.concat(Stream.of(reason.name()), reason.wireAliases.stream())
                        .map(code -> Map.entry(code, reason)))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
